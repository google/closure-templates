/*
 * Copyright 2018 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.template.soy.data;

import static com.google.common.collect.ImmutableSet.toImmutableSet;
import static com.google.template.soy.shared.internal.Sanitizers.HTML5_VOID_ELEMENTS;
import static java.util.Arrays.stream;

import com.google.auto.value.AutoValue;
import com.google.common.base.Ascii;
import com.google.common.base.Preconditions;
import com.google.common.base.Strings;
import com.google.common.collect.ImmutableSet;
import com.google.template.soy.internal.base.UnescapeUtils;
import java.util.ArrayDeque;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Converts HTML to plain text by removing tags, normalizing spaces and converting entities. */
public final class HtmlToText {
  // LINT.IfChange
  /** Pattern for matching `white-space` CSS declarations without backtracking. */
  private static final Pattern WHITE_SPACE_STYLE_PATTERN =
      Pattern.compile(
          "[\t\n\r ]*+white-space[\t\n\r ]*+:[\t\n\r ]*+"
              + "(?:(pre-wrap|pre|break-spaces)|(normal|nowrap))[\t\n\r ]*+",
          Pattern.CASE_INSENSITIVE);

  private static final Pattern TAG_HEAD_PATTERN =
      Pattern.compile("<(?:!|(/?[a-zA-Z][a-zA-Z0-9:_-]*))");

  private static final Pattern ATTR_PATTERN =
      Pattern.compile(
          "([a-zA-Z][a-zA-Z0-9:-]*)[\t\n\r ]*(?:=[\t\n\r ]*(?:\"([^\"]*)\"|'([^']*)'))?");

  private static ImmutableSet<String> createOpenTagSet(String... tags) {
    return ImmutableSet.copyOf(tags);
  }

  private static ImmutableSet<String> createOpenAndCloseTagSet(String... tags) {
    return Stream.concat(stream(tags).map(t -> "/" + t), stream(tags)).collect(toImmutableSet());
  }

  private static final ImmutableSet<String> REMOVING_TAGS =
      createOpenTagSet("script", "style", "textarea", "title");
  private static final String WS_PRESERVING_TAGS = "pre";
  private static final String NEWLINE_TAGS = "br";
  private static final ImmutableSet<String> BLOCK_TAGS =
      createOpenAndCloseTagSet(
          "address",
          "blockquote",
          "dd",
          "div",
          "dl",
          "dt",
          "h1",
          "h2",
          "h3",
          "h4",
          "h5",
          "h6",
          "hr",
          "li",
          "ol",
          "p",
          "pre",
          "table",
          "tr",
          "ul");
  private static final ImmutableSet<String> TAB_TAGS = createOpenTagSet("td", "th");
  private static final Pattern HTML_WHITESPACE = Pattern.compile("[ \t\r\n]+");

  private static boolean endsWithNewline(StringBuffer builder) {
    return builder.length() == 0 || builder.charAt(builder.length() - 1) == '\n';
  }

  private static boolean emptyOrEndsWithWhitespace(StringBuffer builder) {
    return builder.length() == 0 || " \t\r\n".indexOf(builder.charAt(builder.length() - 1)) >= 0;
  }

  private static boolean matchesTag(String tag, ImmutableSet<String> tagSet) {
    return tagSet.contains(tag);
  }

  private static boolean matchesTag(String tag, String tagSet) {
    return tagSet.equals(tag);
  }

  private static void replaceChar(StringBuffer builder, char from, char to) {
    for (int i = 0; i < builder.length(); ++i) {
      if (builder.charAt(i) == from) {
        builder.setCharAt(i, to);
      }
    }
  }

  private HtmlToText() {}

  public static String convert(SoyValue value) {
    if (value == null || value.isNullish()) {
      return "";
    }
    if (!(value instanceof SanitizedContent)) {
      return value.stringValue();
    }
    Preconditions.checkArgument(
        ((SanitizedContent) value).getContentKind() == SanitizedContent.ContentKind.HTML);
    String html = value.stringValue();

    return new HtmlToTextConverter().convert(html);
  }

  private static class HtmlToTextConverter {

    Matcher whitespaceMatcher = null;
    Matcher styleMatcher = null;
    Matcher attrMatcher = null;
    ArrayDeque<TagAndWs> preserveWhitespaceStack = new ArrayDeque<>();

    // Reuse matchers, this saves a lot of allocations.
    private void resetWhitespaceMatcher(String html) {
      if (whitespaceMatcher == null) {
        whitespaceMatcher = HTML_WHITESPACE.matcher(html);
      } else {
        whitespaceMatcher.reset(html);
      }
    }

    private void resetStyleMatcher(String styleDecl) {
      if (styleMatcher == null) {
        styleMatcher = WHITE_SPACE_STYLE_PATTERN.matcher(styleDecl);
      } else {
        styleMatcher.reset(styleDecl);
      }
    }

    private void resetAttrMatcher(String attrs) {
      if (attrMatcher == null) {
        attrMatcher = ATTR_PATTERN.matcher(attrs);
      } else {
        attrMatcher.reset(attrs);
      }
    }

    String convert(String html) {
      StringBuffer text = new StringBuffer(html.length()); // guaranteed to be no bigger than this
      int len = html.length();
      int start = 0;
      String removingUntil = "";
      Matcher tagHeadMatcher = TAG_HEAD_PATTERN.matcher(html);

      int nextCommentEnd = -2;
      int nextLineBreak = -2;
      int nextGt = -2;
      byte[] failedTagStates = null;

      int pos = 0;
      while (true) {
        int offset = len;
        int matchEnd = len;
        String tag = null;
        String attrs = "";
        boolean matched = false;

        while (nextGt != -1 && pos < len) {
          if (!tagHeadMatcher.find(pos)) {
            break;
          }
          int lt = tagHeadMatcher.start();
          if (nextGt <= lt) {
            nextGt = html.indexOf('>', lt + 1);
          }
          if (nextGt == -1) {
            break;
          }

          String matchedTag = tagHeadMatcher.group(1);
          if (matchedTag == null && html.startsWith("!--", lt + 1)) {
            if (nextCommentEnd != -1 && nextCommentEnd < lt + 4) {
              nextCommentEnd = html.indexOf("-->", lt + 4);
            }
            if (nextCommentEnd != -1) {
              if (nextLineBreak != -1 && nextLineBreak < lt + 4) {
                nextLineBreak = findNextCommentLineBreak(html, lt + 4);
              }
              if (nextLineBreak == -1 || nextLineBreak >= nextCommentEnd) {
                offset = lt;
                matchEnd = nextCommentEnd + 3;
                matched = true;
                break;
              }
            }
          }

          int attrStart = tagHeadMatcher.end();
          int gtIndex = scanTagEnd(html, attrStart, failedTagStates);
          if (gtIndex != -1) {
            offset = lt;
            matchEnd = gtIndex + 1;
            tag = matchedTag;
            attrs = html.substring(attrStart, gtIndex);
            matched = true;
            break;
          }

          if (failedTagStates == null) {
            if (html.indexOf('<', lt + 1) == -1) {
              break;
            }
            failedTagStates = new byte[len];
            Preconditions.checkState(scanTagEnd(html, attrStart, failedTagStates) == -1);
          }
          pos = lt + 1;
        }

        String lowerCaseTag = tag != null ? Ascii.toLowerCase(tag) : null;
        if (removingUntil.isEmpty()) {
          String chunk = html.substring(start, offset);
          chunk = UnescapeUtils.unescapeHtml(chunk);

          if (!shouldPreserveWhitespace()) {
            resetWhitespaceMatcher(chunk);
            // collapse internal whitespace sequences to a single space
            // perform this loop inline so we can append directly to text instead of allocating
            // intermediate strings which is how Matcher.replaceAll works
            while (whitespaceMatcher.find()) {
              // if the current builder ends with whitespace and we see whitespace at the beginning
              // of this chunk, just skip it.
              if (whitespaceMatcher.start() == 0 && emptyOrEndsWithWhitespace(text)) {
                whitespaceMatcher.appendReplacement(text, "");
              } else {
                whitespaceMatcher.appendReplacement(text, " ");
              }
            }
            whitespaceMatcher.appendTail(text);
          } else {
            text.append(chunk);
          }
          if (lowerCaseTag != null) {
            if (matchesTag(lowerCaseTag, REMOVING_TAGS)) {
              removingUntil = '/' + lowerCaseTag;
            } else if (matchesTag(lowerCaseTag, NEWLINE_TAGS)) {
              text.append('\n');
            } else if (matchesTag(lowerCaseTag, BLOCK_TAGS)) {
              if (!endsWithNewline(text)) {
                text.append('\n');
              }
            } else if (matchesTag(lowerCaseTag, TAB_TAGS)) {
              text.append('\t');
            }

            if (!HTML5_VOID_ELEMENTS.contains(lowerCaseTag)) {
              updatePreserveWhitespaceStack(lowerCaseTag, attrs);
            }
          }
        } else if (removingUntil.equals(lowerCaseTag)) {
          removingUntil = "";
        }
        if (!matched) {
          break;
        }
        start = matchEnd;
        pos = matchEnd;
      }
      // replace non-breaking spaces with spaces, then return the text;
      replaceChar(text, '\u00A0', ' ');
      return text.toString();
    }

    private boolean shouldPreserveWhitespace() {
      return !preserveWhitespaceStack.isEmpty()
          && preserveWhitespaceStack.peek().preserveWhitespace();
    }

    private Optional<Boolean> getStylePreservesWhitespace(String style) {
      int pos = 0;
      while (pos <= style.length()) {
        int semi = style.indexOf(';', pos);
        int end = semi == -1 ? style.length() : semi;
        resetStyleMatcher(style.substring(pos, end));
        if (styleMatcher.matches()) {
          return Optional.of(styleMatcher.group(1) != null);
        }
        if (semi == -1) {
          break;
        }
        pos = semi + 1;
      }
      return Optional.empty();
    }

    private Optional<Boolean> getAttributesPreserveWhitespace(String attrs) {
      if (Strings.isNullOrEmpty(attrs)) {
        return Optional.empty();
      }

      resetAttrMatcher(attrs);
      while (attrMatcher.find()) {
        String style = attrMatcher.group(2) != null ? attrMatcher.group(2) : attrMatcher.group(3);
        if (style != null && Ascii.equalsIgnoreCase(attrMatcher.group(1), "style")) {
          return style.isEmpty() ? Optional.empty() : getStylePreservesWhitespace(style);
        }
      }
      return Optional.empty();
    }

    private void updatePreserveWhitespaceStack(String lowerCaseTag, String attrs) {
      if (lowerCaseTag.charAt(0) == '/') {
        lowerCaseTag = lowerCaseTag.substring(1);
        // Pop tags until we pop one that matches the current closing tag. This means we're
        // effectively automatically closing tags that aren't explicitly closed.
        while (!preserveWhitespaceStack.isEmpty()
            && !preserveWhitespaceStack.pop().tagName().equals(lowerCaseTag)) {}
      } else if (matchesTag(lowerCaseTag, WS_PRESERVING_TAGS)) {
        preserveWhitespaceStack.push(TagAndWs.of(lowerCaseTag, true));
      } else {
        // If attribute don't specify whitespace preservation, inherit from parent tag.
        boolean preserveWhitespace =
            getAttributesPreserveWhitespace(attrs).orElseGet(this::shouldPreserveWhitespace);

        preserveWhitespaceStack.push(TagAndWs.of(lowerCaseTag, preserveWhitespace));
      }
    }
  }

  private static boolean isCommentLineBreak(char ch) {
    return ch == '\n' || ch == '\r' || ch == '\u0085' || ch == '\u2028' || ch == '\u2029';
  }

  private static int findNextCommentLineBreak(String html, int fromIndex) {
    for (int i = fromIndex; i < html.length(); i++) {
      if (isCommentLineBreak(html.charAt(i))) {
        return i;
      }
    }
    return -1;
  }

  private static int scanTagEnd(String html, int start, byte[] failedStates) {
    int len = html.length();
    int i = start;
    // 0 = outside quotes, 1 = inside double quotes, 2 = inside single quotes.
    int state = 0;
    while (i < len) {
      if (failedStates != null) {
        int bit = 1 << state;
        if ((failedStates[i] & bit) != 0) {
          return -1;
        }
        failedStates[i] |= (byte) bit;
      }
      char ch = html.charAt(i);
      if (state == 0) {
        if (ch == '>') {
          return i;
        }
        if (ch == '"') {
          state = 1;
        } else if (ch == '\'') {
          state = 2;
        }
      } else if (state == 1) {
        if (ch == '"') {
          state = 0;
        }
      } else {
        if (ch == '\'') {
          state = 0;
        }
      }
      i++;
    }
    return -1;
  }

  // LINT.ThenChange(
  //     ../../../../../../../../../javascript/template/soy/soyutils_usegoog.js:htmlToText,
  //     ../../../../../../python/runtime/sanitize.py:htmlToText)

  @AutoValue
  abstract static class TagAndWs {
    static TagAndWs of(String tagName, boolean preserveWhitespace) {
      return new AutoValue_HtmlToText_TagAndWs(tagName, preserveWhitespace);
    }

    abstract String tagName();

    abstract boolean preserveWhitespace();
  }
}
