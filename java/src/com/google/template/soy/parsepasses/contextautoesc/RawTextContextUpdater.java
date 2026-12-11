/*
 * Copyright 2010 Google Inc.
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

package com.google.template.soy.parsepasses.contextautoesc;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.base.Preconditions.checkState;

import com.google.auto.value.AutoValue;
import com.google.common.base.MoreObjects;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.template.soy.internal.base.UnescapeUtils;
import com.google.template.soy.parsepasses.contextautoesc.Context.AttributeEndDelimiter;
import com.google.template.soy.parsepasses.contextautoesc.Context.HtmlHtmlAttributePosition;
import com.google.template.soy.parsepasses.contextautoesc.Context.UriPart;
import com.google.template.soy.parsepasses.contextautoesc.Context.UriType;
import com.google.template.soy.soytree.HtmlContext;
import com.google.template.soy.soytree.RawTextNode;
import java.util.IdentityHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

/**
 * Propagates {@link Context}s across raw text chunks using a state-machine parser for HTML/CSS/JS.
 *
 * <p>Given some raw JS text {@code var x = "foo";} and the {@link Context#JS JS} starting context,
 * this class will decompose the rawText into a number of tokens and compute follow on contexts for
 * each.
 *
 * <table>
 * <tr><td>{@code var x = "}</td><td>{@link HtmlContext#JS}</td></tr>
 * <tr><td>{@code foo}</td><td>{@link HtmlContext#JS_DQ_STRING}</td></tr>
 * <tr><td>{@code ";}</td><td>{@link HtmlContext#JS}</td></tr>
 * </table>
 *
 * <h2>A note on regular expressions.
 *
 * <p>This class uses a number of regular expressions to detect context transition boundaries and it
 * uses the Java builtin regex engine. This is a backtracking regex engine and so has the
 * possibility of failing with stack overflow errors on large inputs. This is normally triggered by
 * the following:
 *
 * <ul>
 *   <li>A regex containing a repeated alternation e.g. {@code (A|B)+}
 *   <li>A large input string, that matches with many repetitions.
 * </ul>
 *
 * <p>To cope with this you can do a few things
 *
 * <ul>
 *   <li>Move repetition inside the alternation where possible e.g. {@code (A+|B+)+}
 *   <li>Make the repetition quantifiers possesive e.g. {@code (A|B)++}. This causes the engine to
 *       'commit' to a choice and thus avoid recursion.
 * </ul>
 *
 * <p>The other option would be to switch to a different regex engine less prone to these issues
 * like RE2. However, there are some downsides
 *
 * <ul>
 *   <li>The java implementations are not as performant or require the use of native libraries.
 *   <li>It would add a new open source dependency.
 * </ul>
 *
 * <p>So, for the time being we should just be careful.
 */
final class RawTextContextUpdater {

  private static final int MATCH_CACHE_THRESHOLD = 128;

  /**
   * @param rawTextNode A chunk of HTML/CSS/JS.
   * @param context The context before rawText.
   * @return the next context transition.
   */
  public static Context processRawText(RawTextNode rawTextNode, Context context) {
    String rawText = rawTextNode.getRawText();
    // If we are in an attribute value, then decode the text.
    if (context.delimType() != AttributeEndDelimiter.NONE) {
      // this text is part of an attribute value,  so we should unescape it.
      // NOTE: our caller guarantees (by way of the html parser) that this text cannot exceed the
      // bounds of the attribute, so we can just unescape the whole thing.
      rawText = UnescapeUtils.unescapeHtml(rawText);
    }
    int offset = 0;
    int length = rawText.length();
    RawTextContextUpdater cu = new RawTextContextUpdater(context, length > MATCH_CACHE_THRESHOLD);
    while (offset < length) {
      offset += cu.processNextToken(rawTextNode, offset, rawText);
    }
    return cu.context;
  }

  private Context context;
  private final boolean enableMatchCache;
  @Nullable private MatchCache matchCache;

  private RawTextContextUpdater(Context context, boolean enableMatchCache) {
    this.context = checkNotNull(context);
    this.enableMatchCache = enableMatchCache;
  }

  /**
   * Consume a portion of text and compute the next context. Output is stored in member variables.
   *
   * @param node The node currently being processed
   * @param offset The offset into the node where text starts
   * @param text The full text string being processed (remaining slice is {@code [offset, len)}).
   * @return the number of characters consumed
   */
  private int processNextToken(RawTextNode node, int offset, String text) {
    // Find the transition whose pattern matches earliest in the raw text (and is applicable)
    Processor processor = TRANSITIONS.get(context.state());
    if (processor == null) {
      throw new NullPointerException(
          "no transitions for state: "
              + context.state()
              + " @"
              + node.substringLocation(offset, offset + 1));
    }
    MatchCache cache = null;
    if (enableMatchCache && processor.usesMatchCache()) {
      if (matchCache == null) {
        matchCache = new MatchCache();
      }
      cache = matchCache;
    }
    Processor.Result result = processor.processText(context, node, offset, text, cache);
    this.context = result.nextContext();
    return result.numCharactersConsumed();
  }

  /**
   * Per-{@link #processRawText} cache of next literal/regex match positions across monotonically
   * advancing offsets, turning repeated full-suffix scans from O(N^2) into O(N).
   */
  static final class MatchCache {
    @Nullable private IdentityHashMap<Transition, CachedPattern> patternCache;
    @Nullable private IdentityHashMap<Transition, Integer> literalCache;

    private int findLiteral(Transition transition, String text, int offset) {
      if (literalCache == null) {
        literalCache = new IdentityHashMap<>(8);
      }
      Integer cached = literalCache.get(transition);
      if (cached != null) {
        int pos = cached;
        if (pos == -1 || pos >= offset) {
          return pos;
        }
      }
      int pos = text.indexOf(transition.literal, offset);
      literalCache.put(transition, pos);
      return pos;
    }

    private CachedPattern getPattern(Transition transition, String text) {
      if (patternCache == null) {
        patternCache = new IdentityHashMap<>(8);
      }
      CachedPattern cached = patternCache.get(transition);
      if (cached == null) {
        cached = new CachedPattern(transition, text);
        patternCache.put(transition, cached);
      }
      return cached;
    }
  }

  private static final class CachedPattern {
    final Matcher findMatcher;
    @Nullable final Matcher anchorMatcher;
    boolean hasScanned;
    int lastScannedOffset = -1;
    int nextStart = -1;

    CachedPattern(Transition transition, String text) {
      this.findMatcher = transition.pattern.matcher(text);
      this.anchorMatcher = transition.hasStartAnchor ? transition.pattern.matcher(text) : null;
    }

    @Nullable
    Matcher findEarliest(int offset, int length) {
      boolean staleAnchor =
          anchorMatcher != null && nextStart == offset && offset > lastScannedOffset;
      if (!hasScanned || (nextStart != -1 && (nextStart < offset || staleAnchor))) {
        findMatcher.region(offset, length);
        if (findMatcher.find()) {
          nextStart = findMatcher.start();
        } else {
          nextStart = -1;
        }
        hasScanned = true;
        lastScannedOffset = offset;
        return nextStart != -1 ? findMatcher : null;
      }
      if (anchorMatcher != null && offset > lastScannedOffset) {
        anchorMatcher.region(offset, length);
        if (anchorMatcher.lookingAt()) {
          return anchorMatcher;
        }
      }
      return nextStart != -1 ? findMatcher : null;
    }
  }

  interface Processor {
    @AutoValue
    abstract class Result {
      static Result create(Context next, int numCharactersConsumed) {
        return new AutoValue_RawTextContextUpdater_Processor_Result(next, numCharactersConsumed);
      }

      abstract Context nextContext();

      abstract int numCharactersConsumed();
    }

    default boolean usesMatchCache() {
      return false;
    }

    Result processText(
        Context context,
        RawTextNode node,
        int offset,
        String text,
        @Nullable MatchCache matchCache);
  }

  private static final class TransitionSetProcessor implements Processor {
    static TransitionSetProcessor of(Transition... transitions) {
      return new TransitionSetProcessor(ImmutableList.copyOf(transitions));
    }

    final ImmutableList<Transition> transitions;
    final boolean hasPatternOrLiteral;

    TransitionSetProcessor(ImmutableList<Transition> transitions) {
      this.transitions = transitions;
      boolean patternOrLiteral = false;
      for (Transition transition : transitions) {
        if (transition.pattern != null || transition.literal != null) {
          patternOrLiteral = true;
          break;
        }
      }
      this.hasPatternOrLiteral = patternOrLiteral;
    }

    @Override
    public boolean usesMatchCache() {
      return hasPatternOrLiteral;
    }

    @Override
    public Result processText(
        Context context,
        RawTextNode node,
        int offset,
        String text,
        @Nullable MatchCache matchCache) {
      // Find the transition whose pattern matches earliest in the raw text (and is applicable)
      int length = text.length();
      int numCharsConsumed;
      Context next;
      int earliestStart = Integer.MAX_VALUE;
      int earliestEnd = -1;
      Transition earliestTransition = null;
      Matcher earliestMatcher = null;
      for (Transition transition : transitions) {
        if (earliestStart == offset) {
          break;
        }
        if (transition.pattern != null) {
          if (!transition.isApplicableTo(context)) {
            continue;
          }
          try {
            Matcher matcher;
            if (matchCache != null) {
              matcher = matchCache.getPattern(transition, text).findEarliest(offset, length);
            } else {
              Matcher m = transition.pattern.matcher(text).region(offset, length);
              matcher = m.find() ? m : null;
            }
            if (matcher != null && matcher.start() < earliestStart) {
              earliestStart = matcher.start();
              earliestEnd = matcher.end();
              earliestTransition = transition;
              earliestMatcher = matcher;
            }
          } catch (StackOverflowError soe) {
            // catch and annotate with the pattern.
            throw new RuntimeException(
                String.format(
                    "StackOverflow while trying to match: '%s' in context %s starting @ %s",
                    transition.pattern, context, node.substringLocation(offset, offset + 1)),
                soe);
          }
        } else if (transition.literal != null) {
          if (!transition.isApplicableTo(context)) {
            continue;
          }
          int index =
              matchCache != null
                  ? matchCache.findLiteral(transition, text, offset)
                  : text.indexOf(transition.literal, offset);
          if (index != -1 && index < earliestStart) {
            earliestStart = index;
            earliestEnd = index + transition.literal.length();
            earliestTransition = transition;
            earliestMatcher = null;
          }
        } else {
          if (length < earliestStart && transition.isApplicableTo(context)) {
            earliestStart = length;
            earliestEnd = length;
            earliestTransition = transition;
            earliestMatcher = null;
          }
        }
      }

      if (earliestTransition != null) {
        // the earliest start might be at the end for null transitions.
        int transitionOffset = earliestStart < length ? earliestStart : offset;
        next =
            earliestTransition.computeNextContext(node, transitionOffset, context, earliestMatcher);
        numCharsConsumed = earliestEnd - offset;
      } else {
        throw SoyAutoescapeException.createWithNode(
            "Error determining next state when encountering \""
                + text.substring(offset)
                + "\" in "
                + context,
            // calculate a raw text node that points at the beginning of the string that couldn't
            // bet matched.
            node.substring(Integer.MAX_VALUE /* bogus id */, offset));
      }
      if (numCharsConsumed == 0 && next.state() == context.state()) {
        throw new IllegalStateException(
            "Infinite loop at `" + text.substring(offset) + "` / " + context);
      }
      return Result.create(next, numCharsConsumed);
    }
  }

  /**
   * Encapsulates a grammar production and the context after that production is seen in a chunk of
   * HTML/CSS/JS input.
   */
  private abstract static class Transition {
    // If both fields are null, then this is a special 'self transition' that matches the end of
    // input.  This is used to create a base case in matching multiple transitions.

    /**
     * Returns whether {@code regex} contains a region-start or boundary anchor ({@code ^} outside
     * {@code [...]}, {@code \b}, {@code \B}, {@code \A}, {@code \G}) whose matchability can change
     * as {@code region(offset, length)} advances.
     */
    private static boolean hasStartAnchor(String regex) {
      boolean inCharClass = false;
      for (int i = 0; i < regex.length(); i++) {
        char c = regex.charAt(i);
        if (c == '\\') {
          if (i + 1 < regex.length()) {
            char next = regex.charAt(++i);
            if (!inCharClass && (next == 'b' || next == 'B' || next == 'A' || next == 'G')) {
              return true;
            }
          }
        } else if (c == '[') {
          inCharClass = true;
        } else if (c == ']') {
          inCharClass = false;
        } else if (c == '^' && !inCharClass) {
          return true;
        }
      }
      return false;
    }

    /** Matches a pattern. */
    @Nullable final Pattern pattern;

    /**
     * Whether {@link #pattern} may match differently at a region start boundary ({@code ^}, {@code
     * \b}, {@code \B}, {@code \A}, {@code \G}).
     */
    final boolean hasStartAnchor;

    /** For matching a literal string. */
    @Nullable final String literal;

    Transition(Pattern pattern) {
      this.pattern = pattern;
      String regex = pattern.pattern();
      checkArgument(
          !regex.contains("(?<=") && !regex.contains("(?<!"),
          "Lookbehind patterns are not supported by MatchCache: %s",
          regex);
      this.hasStartAnchor = hasStartAnchor(regex);
      this.literal = null;
    }

    Transition(String literal) {
      this.pattern = null;
      this.hasStartAnchor = false;
      this.literal = literal;
    }

    Transition() {
      this.pattern = null;
      this.hasStartAnchor = false;
      this.literal = null;
    }

    /**
     * True iff this transition is applicable in {@code prior} context. Evaluated before matching so
     * inapplicable transitions can be skipped without scanning.
     *
     * @param prior The context before scanning for this transition.
     */
    boolean isApplicableTo(Context prior) {
      return true;
    }

    /**
     * Computes the context that this production transitions to after rawText[0:matcher.end()].
     *
     * @param originalNode The original raw text node
     * @param offset The current offset into the node, useful for calculating better locations for
     *     error messages
     * @param prior The context prior to the token in matcher.
     * @param matcher The token matched by {@code this.pattern} or {@code null} if this transition
     *     uses a {@code literal}
     * @return The context after the given token.
     */
    Context computeNextContext(
        RawTextNode originalNode, int offset, Context prior, @Nullable Matcher matcher) {
      return computeNextContext(prior, matcher);
    }

    /**
     * Computes the context that this production transitions to after rawText[0:matcher.end()].
     *
     * @param prior The context prior to the token in matcher.
     * @param matcher The token matched by {@code this.pattern} or {@code null} if this transition
     *     uses a {@code literal}
     * @return The context after the given token.
     */
    Context computeNextContext(Context prior, @Nullable Matcher matcher) {
      throw new AbstractMethodError();
    }

    @Override
    public String toString() {
      return MoreObjects.toStringHelper(this)
          .add("pattern", pattern)
          .add("literal", literal)
          .omitNullValues()
          .toString();
    }
  }

  /** A transition to the given state. */
  private static Transition makeTransitionToStateLiteral(String literal, HtmlContext state) {
    return new Transition(literal) {
      @Override
      Context computeNextContext(Context prior, Matcher matcher) {
        return prior.transitionToState(state);
      }
    };
  }

  private static Transition makeTransitionToState(Pattern regex, HtmlContext state) {
    return new Transition(regex) {
      @Override
      Context computeNextContext(Context prior, Matcher matcher) {
        return prior.transitionToState(state);
      }
    };
  }

  /** A transition to an state. */
  private static Transition makeTransitionToError(Pattern regex, String message) {
    return new Transition(regex) {
      @Override
      Context computeNextContext(RawTextNode node, int offset, Context prior, Matcher matcher) {
        throw SoyAutoescapeException.createWithNode(
            message, node.substring(Integer.MAX_VALUE, offset));
      }
    };
  }

  /** A transition that consumes some content without changing state. */
  private static Transition makeTransitionToSelf(Pattern regex) {
    return new Transition(regex) {
      @Override
      Context computeNextContext(Context prior, Matcher matcher) {
        return prior;
      }
    };
  }

  /** Consumes the entire content without change if nothing else matched. */
  private static final Transition TRANSITION_TO_SELF =
      new Transition() {
        @Override
        Context computeNextContext(Context prior, Matcher matcher) {
          return prior;
        }
      };

  // Matching at the end is lowest possible precedence.

  private static UriPart getNextUriPart(
      RawTextNode node, int offset, UriPart uriPart, char matchChar) {
    // This switch statement is designed to process a URI in order via a sequence of fall throughs.
    switch (uriPart) {
      case MAYBE_SCHEME:
      case MAYBE_VARIABLE_SCHEME:
        // From the RFC: https://tools.ietf.org/html/rfc3986#section-3.1
        // scheme = ALPHA *( ALPHA / DIGIT / "+" / "-" / "." )
        // At this point, our goal is to try to prove that we've safely left the scheme, and then
        // transition to a more specific state.

        if (matchChar == ':') {
          // Ah, it looks like we might be able to conclude we've set the scheme, but...
          if (uriPart == UriPart.MAYBE_VARIABLE_SCHEME) {
            // At the start of a URL, and we already saw a print statement, and now we suddenly
            // see a colon. While this could be relatively safe if it's a {$host}:{$port} pair,
            // at compile-time, we can't be sure that "$host" isn't something like "javascript"
            // and "$port" isn't "deleteMyAccount()".
            throw SoyAutoescapeException.createWithNode(
                "Soy can't safely process a URI that might start with a variable scheme. "
                    + "For example, {$x}:{$y} could have an XSS if $x is 'javascript' and $y is "
                    + "attacker-controlled. Either use a hard-coded scheme, or introduce "
                    + "disambiguating characters (e.g. http://{$x}:{$y}, ./{$x}:{$y}, or "
                    + "{$x}?foo=:{$y})",
                node.substring(/* newId= */ Integer.MAX_VALUE, offset));
          } else {
            // At the start of the URL, and we just saw some hard-coded characters and a colon,
            // like http:. This is safe (assuming it's a good scheme), and now we're on our way to
            // the authority. Note if javascript: was seen, we would have scanned it already and
            // entered a separate state (unless the developer is malicious and tries to obscure it
            // via a conditional).
            return UriPart.AUTHORITY_OR_PATH;
          }
        }

        if (matchChar == '/') {
          // Upon seeing a slash, it's impossible to set a valid scheme anymore. Either we're in the
          // path, or we're starting a protocol-relative URI. (For all we know, we *could* be
          // in the query, e.g. {$base}/foo if $base has a question mark, but sadly we have to go
          // by what we know statically. However, usually query param groups tend to contain
          // ampersands and equal signs, which we check for later heuristically.)
          return UriPart.AUTHORITY_OR_PATH;
        }

        if ((matchChar == '=' || matchChar == '&') && uriPart == UriPart.MAYBE_VARIABLE_SCHEME) {
          // This case is really special, and is only seen in cases like href="{$x}&amp;foo={$y}" or
          // href="{$x}foo={$y}".  While in this case we can never be sure that we're in the query
          // part, we do know two things:
          //
          // 1) We can't possibly set a dangerous scheme, since no valid scheme contains = or &
          // 2) Within QUERY, all print statements are encoded as a URI component, which limits
          // the damage that can be done; it can't even break into another path segment.
          // Therefore, it is secure to assume this.
          //
          // Note we can safely handle ampersand even in HTML contexts because attribute values
          // are processed unescaped.
          return UriPart.QUERY;
        }
      // fall through
      case AUTHORITY_OR_PATH:
      // fall through
      case UNKNOWN_PRE_FRAGMENT:
        if (matchChar == '?') {
          // Upon a ? we can be pretty sure we're in the query. While it's possible for something
          // like {$base}?foo=bar to be in the fragment if $base contains a #, it's safe to assume
          // we're in the query, because query params are escaped more strictly than the fragment.
          return UriPart.QUERY;
        }
      // fall through
      case QUERY:
      case UNKNOWN:
        if (matchChar == '#') {
          // A # anywhere proves we're in the fragment, even if we're already in the fragment.
          return UriPart.FRAGMENT;
        }
      // fall through
      case FRAGMENT:
        // No transitions for fragment.
        return uriPart;
      case DANGEROUS_SCHEME:
        // Dangerous schemes remain dangerous.
        return UriPart.DANGEROUS_SCHEME;
      case TRUSTED_RESOURCE_URI_END:
        throw new AssertionError("impossible");
      case NONE:
      // generally impossible
      case START:
        // fall-through.  this should have been handled by our callers
    }
    throw new AssertionError("Unanticipated URI part: " + uriPart);
  }

  /**
   * Transition between different parts of an http-like URL.
   *
   * <p>This happens on the first important URI character, or upon seeing the end of the raw text
   * segment and not seeing anything else.
   */
  private static final Transition URI_PART_TRANSITION =
      new Transition(Pattern.compile("([:./&?=#])|\\z")) {
        @Override
        boolean isApplicableTo(Context prior) {
          return prior.uriType() != UriType.TRUSTED_RESOURCE;
        }

        @Override
        Context computeNextContext(RawTextNode node, int offset, Context prior, Matcher matcher) {
          UriPart uriPart = prior.uriPart();
          if (uriPart == UriPart.START) {
            uriPart = UriPart.MAYBE_SCHEME;
          }
          String match = matcher.group(1);
          if (match != null) {
            checkState(match.length() == 1);
            uriPart = getNextUriPart(node, offset, uriPart, match.charAt(0));
          }
          return prior.derive(uriPart);
        }
      };

  /** Transition to detect dangerous URI schemes. */
  private static final Transition URI_START_TRANSITION =
      new Transition(Pattern.compile("(?i)^(javascript|data|blob|filesystem):")) {
        @Override
        boolean isApplicableTo(Context prior) {
          return prior.uriPart() == UriPart.START && prior.uriType() != UriType.TRUSTED_RESOURCE;
        }

        @Override
        Context computeNextContext(Context prior, Matcher matcher) {
          // TODO(gboyer): Ban all but whitelisted schemes.
          return prior.derive(UriPart.DANGEROUS_SCHEME);
        }
      };

  /**
   * Transition between different parts of a trusted resource uri http-like URL.
   *
   * <p>We don't use the normal URI derivation algorithm because for trusted_resource_uris we have
   * stricter rules.
   *
   * <ul>
   *   <li>If a scheme is present, it must be {@code https}
   *   <li>We don't allow partial scheme or hosts
   *   <li>from URI START we must end up in AUTHORITY_OR_PATH, though in our case it really just
   *       means PATH
   * </ul>
   */
  private static class TrustedResourceUriPartTransition extends Transition {
    private static final Pattern BASE_URL_PATTERN =
        Pattern.compile(
            "^((https:)?//[0-9a-z.:\\[\\]-]+/" // Origin.
                + "|/[^/\\\\]" // Absolute path.
                + "|[^:/\\\\]+/" // Relative path.
                + "|[^:/\\\\]*[?#]" // Query string or fragment.
                + "|about:blank#" // about:blank with fragment.
                + ")",
            Pattern.CASE_INSENSITIVE);

    TrustedResourceUriPartTransition(Pattern pattern) {
      super(pattern);
    }

    /** Matches the whole string. */
    TrustedResourceUriPartTransition() {
      super();
    }

    @Override
    boolean isApplicableTo(Context prior) {
      return prior.uriType() == UriType.TRUSTED_RESOURCE;
    }

    @Override
    Context computeNextContext(
        RawTextNode node, int offset, Context context, @Nullable Matcher matcher) {
      String match = matcher == null ? node.getRawText().substring(offset) : matcher.group();
      switch (context.uriPart()) {
        case START:
          // Most of the work is here.  We expect the match to be one of the following forms:
          // - https://foo/  NOTYPO
          // - //foo/
          // - Absolute or relative path.
          // This emulates the behavior of the safevalues.trustedResourceUrl tag template function
          // NOTE: In all cases we require that the fixed portion of the URL ends in path context.
          // This is important to make sure that neither scheme nor host are potentially attacker
          // controlled.
          // Additionally, we will escapeUri all dynamic parts of the URL after this point which
          // allows some things like query parameters to be set using untrusted content.
          if (!BASE_URL_PATTERN.matcher(match).find()) {
            // If the prefix is not allowed then we switch to UriPart.END meaning that we don't
            // allow anything after this node (the whole URI must be fixed).
            context = context.derive(UriPart.TRUSTED_RESOURCE_URI_END);
            break;
          } else {
            context = context.derive(UriPart.AUTHORITY_OR_PATH);
          }
        // and fall-through
        case AUTHORITY_OR_PATH:
          int queryIndex = match.indexOf('?');
          if (queryIndex == -1) {
            // this might occur if a dynamic node ended with some query parameters
            queryIndex = match.indexOf('&');
          }
          if (queryIndex != -1) {
            context = context.derive(UriPart.QUERY);
          }
        // fall-through
        case QUERY:
          if (match.indexOf('#') == -1) {
            // still in the query
            return context;
          }
          context = context.derive(UriPart.FRAGMENT);
          break;
        case FRAGMENT:
          // fragment is the end
          return context;
        case TRUSTED_RESOURCE_URI_END:
          return context;
        case DANGEROUS_SCHEME:
        case MAYBE_SCHEME:
        case MAYBE_VARIABLE_SCHEME:
        case UNKNOWN:
        case UNKNOWN_PRE_FRAGMENT:
          throw SoyAutoescapeException.createWithNode(
              "Cannot safely process this TrustedResourceUri at compile time. "
                  + "TrustedResourceUris must have a statically identifiable scheme and host. "
                  + "Either use a hard-coded scheme, or move the calculation of this URL outside "
                  + "of the template and use an ordaining API.",
              node.substring(/* newId= */ Integer.MAX_VALUE, offset));
        case NONE:
          throw new AssertionError("impossible");
      }
      return context;
    }
  }

  /** Matches the beginning of a CSS URI with the delimiter, if any, in group 1. */
  private static Transition makeCssUriTransition(Pattern regex, UriType uriType) {
    return new Transition(regex) {
      @Override
      Context computeNextContext(Context prior, Matcher matcher) {
        String delim = matcher.group(1);
        HtmlContext state;
        if ("\"".equals(delim)) {
          state = HtmlContext.CSS_DQ_URI;
        } else if ("'".equals(delim)) {
          state = HtmlContext.CSS_SQ_URI;
        } else {
          state = HtmlContext.CSS_URI;
        }
        return prior
            .toBuilder()
            .withState(state)
            .withUriType(uriType)
            .withUriPart(UriPart.START)
            .build();
      }
    };
  }

  private static final class JsLexerProcessor implements Processor {
    static final JsLexerProcessor INSTANCE = new JsLexerProcessor();

    @Override
    public Result processText(
        Context context,
        RawTextNode node,
        int offset,
        String text,
        @Nullable MatchCache matchCache) {
      try {

        Context next = JsLexerTokenManager.calculateTransitions(context, text, offset);
        return Result.create(next, text.length() - offset);
      } catch (LexerError le) {
        throw SoyAutoescapeException.createWithNode(
            le.getReason(),
            node.substring(/* newId= */ Integer.MAX_VALUE, offset + le.getOffset()));
      }
    }
  }

  /**
   * For each state, a group of rules for consuming raw text and how that affects the document
   * context. The rules each have an associated pattern, and the rule whose pattern matches earliest
   * in the text wins.
   */
  private static final ImmutableMap<HtmlContext, Processor> TRANSITIONS =
      ImmutableMap.<HtmlContext, Processor>builder()
          // All edges in or out of pcdata, comment or attr value are triggered by nodes and thus
          // handled by the InferenceEngine.
          .put(HtmlContext.HTML_PCDATA, TransitionSetProcessor.of(TRANSITION_TO_SELF))
          .put(HtmlContext.HTML_COMMENT, TransitionSetProcessor.of(TRANSITION_TO_SELF))
          .put(HtmlContext.HTML_NORMAL_ATTR_VALUE, TransitionSetProcessor.of(TRANSITION_TO_SELF))
          .put(
              HtmlContext.HTML_META_REFRESH_CONTENT,
              TransitionSetProcessor.of(
                  new Transition(
                      Pattern.compile("[,;] *(URL *=? *)?['\"]?", Pattern.CASE_INSENSITIVE)) {
                    @Override
                    Context computeNextContext(Context prior, Matcher matcher) {
                      return prior.toBuilder()
                          .withState(HtmlContext.URI)
                          .withUriType(UriType.REFRESH)
                          .withUriPart(UriPart.START)
                          .build();
                    }
                  },
                  TRANSITION_TO_SELF))
          .put(
              HtmlContext.HTML_HTML_ATTR_VALUE,
              TransitionSetProcessor.of(
                  new Transition() {
                    @Override
                    Context computeNextContext(Context prior, Matcher matcher) {
                      return prior.derive(HtmlHtmlAttributePosition.NOT_START);
                    }
                  },
                  TRANSITION_TO_SELF))
          // The CSS transitions below are based on http://www.w3.org/TR/css3-syntax/#lexical
          .put(
              HtmlContext.CSS,
              TransitionSetProcessor.of(
                  makeTransitionToStateLiteral("/*", HtmlContext.CSS_COMMENT),
                  // TODO: Do we need to support non-standard but widely supported C++ style
                  // comments?
                  // gsearch -i -c -f '\.soy$' '<style[^>]*>[^<]*?\/\/' shows only 3 uses.
                  makeTransitionToStateLiteral("\"", HtmlContext.CSS_DQ_STRING),
                  makeTransitionToStateLiteral("'", HtmlContext.CSS_SQ_STRING),
                  // Although we don't contextually parse CSS, certain property names are only used
                  // in conjunction with images.  This pretty basic regexp does a decent job on CSS
                  // that is not attempting to be malicious (for example, doesn't handle comments).
                  // Note that this can be fooled with {if 1}foo-{/if}background, but it's not worth
                  // really worrying about.
                  makeCssUriTransition(
                      Pattern.compile(
                          "(?i)(?:[^a-z0-9-]|^)\\s*"
                              + "(?:background|background-image|border-image|content"
                              + "|cursor|list-style|list-style-image)"
                              + "\\s*:\\s*url\\s*\\(\\s*(['\"]?)"),
                      UriType.MEDIA),
                  makeCssUriTransition(
                      Pattern.compile("@import\\b(?:\\s+url\\s*\\()?\\s*(['\"]?)"),
                      UriType.TRUSTED_RESOURCE),
                  makeCssUriTransition(
                      Pattern.compile("(?i)\\burl\\s*\\(\\s*(['\"]?)"), UriType.NORMAL),
                  TRANSITION_TO_SELF))
          .put(
              HtmlContext.CSS_COMMENT,
              TransitionSetProcessor.of(
                  makeTransitionToStateLiteral("*/", HtmlContext.CSS), TRANSITION_TO_SELF))
          .put(
              HtmlContext.CSS_DQ_STRING,
              TransitionSetProcessor.of(
                  makeTransitionToStateLiteral("\"", HtmlContext.CSS),
                  makeTransitionToSelf(
                      Pattern.compile("\\\\(?:\r\n?|[\n\f\"])")), // Line continuation or escape.
                  makeTransitionToError(
                      Pattern.compile("[\n\r\f]"), "Newlines not permitted in string literals."),
                  TRANSITION_TO_SELF))
          .put(
              HtmlContext.CSS_SQ_STRING,
              TransitionSetProcessor.of(
                  makeTransitionToStateLiteral("'", HtmlContext.CSS),
                  makeTransitionToSelf(
                      Pattern.compile("\\\\(?:\r\n?|[\n\f'])")), // Line continuation or escape.
                  makeTransitionToError(
                      Pattern.compile("[\n\r\f]"), "Newlines not permitted in string literals."),
                  TRANSITION_TO_SELF))
          .put(
              HtmlContext.CSS_URI,
              TransitionSetProcessor.of(
                  makeTransitionToState(Pattern.compile("[\\)\\s]"), HtmlContext.CSS),
                  URI_PART_TRANSITION,
                  URI_START_TRANSITION,
                  new TrustedResourceUriPartTransition(Pattern.compile("[^);\n\r\f]+")),
                  makeTransitionToError(
                      Pattern.compile("[\"']"), "Quotes not permitted in CSS URIs.")))
          .put(
              HtmlContext.CSS_SQ_URI,
              TransitionSetProcessor.of(
                  makeTransitionToStateLiteral("'", HtmlContext.CSS),
                  URI_PART_TRANSITION,
                  URI_START_TRANSITION,
                  new TrustedResourceUriPartTransition(Pattern.compile("[^'\n\r\f]+")),
                  makeTransitionToSelf(
                      Pattern.compile("\\\\(?:\r\n?|[\n\f'])")), // Line continuation or escape.
                  makeTransitionToError(
                      Pattern.compile("[\n\r\f]"), "Newlines not permitted in string literal.")))
          .put(
              HtmlContext.CSS_DQ_URI,
              TransitionSetProcessor.of(
                  makeTransitionToStateLiteral("\"", HtmlContext.CSS),
                  URI_PART_TRANSITION,
                  URI_START_TRANSITION,
                  new TrustedResourceUriPartTransition(Pattern.compile("[^\n\r\f\"]+")),
                  makeTransitionToSelf(
                      Pattern.compile("\\\\(?:\r\n?|[\n\f\"])")), // Line continuation or escape.
                  makeTransitionToError(
                      Pattern.compile("[\n\r\f]"), "Newlines not permitted in string literal.")))
          .put(HtmlContext.JS, JsLexerProcessor.INSTANCE)
          .put(HtmlContext.JS_BLOCK_COMMENT, JsLexerProcessor.INSTANCE)
          .put(HtmlContext.JS_LINE_COMMENT, JsLexerProcessor.INSTANCE)
          .put(HtmlContext.JS_DQ_STRING, JsLexerProcessor.INSTANCE)
          .put(HtmlContext.JS_SQ_STRING, JsLexerProcessor.INSTANCE)
          .put(HtmlContext.JS_TEMPLATE_LITERAL, JsLexerProcessor.INSTANCE)
          .put(HtmlContext.JS_REGEX, JsLexerProcessor.INSTANCE)
          .put(
              HtmlContext.URI,
              TransitionSetProcessor.of(
                  URI_PART_TRANSITION,
                  URI_START_TRANSITION,
                  new TrustedResourceUriPartTransition()))
          // All edges out of rcdata are triggered by tags which are handled in the InferenceEngine
          .put(HtmlContext.HTML_RCDATA, TransitionSetProcessor.of(TRANSITION_TO_SELF))
          .put(HtmlContext.HTML_SCRIPT_PHRASING_DATA, TransitionSetProcessor.of(TRANSITION_TO_SELF))
          // Text context has no edges except to itself.
          .put(HtmlContext.TEXT, TransitionSetProcessor.of(TRANSITION_TO_SELF))
          .build();

  // TODO: If we need to deal with untrusted templates, then we need to make sure that tokens like
  // <!--, </script>, etc. are never split with empty strings.
  // We could do this by walking all possible paths through each template (both branches for ifs,
  // each case for switches, and the 0,1, and 2+ iteration case for loops).
  // For each template, tokenize the original's rawText nodes using RawTextContextUpdater and then
  // tokenize one single rawText node made by concatenating all rawText.
  // If one contains a sensitive token, e.g. <!--/ and the other doesn't, then we have a potential
  // splitting attack.
  // That and disallow unquoted attributes, and be paranoid about prints especially in the TAG_NAME
  // productions.
}
