/*
 * Copyright 2008 Google Inc.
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

package com.google.template.soy.soytree;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertEquals;

import com.google.common.base.Joiner;
import com.google.template.soy.base.SourceFilePath;
import com.google.template.soy.base.SourceLocation;
import com.google.template.soy.base.SourceLocation.Point;
import com.google.template.soy.base.internal.IncrementingIdGenerator;
import com.google.template.soy.error.ErrorReporter;
import com.google.template.soy.soyparse.SoyFileParser;
import com.google.template.soy.soytree.RawTextNode.SourceOffsets;
import com.google.template.soy.soytree.RawTextNode.SourceOffsets.Reason;
import java.io.StringReader;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 * Unit tests for RawTextNode.
 */
@RunWith(JUnit4.class)
public final class RawTextNodeTest {

  @Test
  public void testToSourceString() {
    RawTextNode rtn = new RawTextNode(0, "Aa`! \n \r \t { }", SourceLocation.UNKNOWN);
    assertEquals("Aa`! {\\n} {\\r} {\\t} {lb} {rb}", rtn.toSourceString());
  }

  @Test
  public void testTabCharNode() {
    TemplateNode template = parseTemplate("{\\t}");

    RawTextNode charNode = (RawTextNode) template.getChild(0);
    assertThat(charNode.toSourceString()).isEqualTo("{\\t}");
    assertThat(charNode.getRawText()).isEqualTo("\t");
    assertThat(charNode.isCommandCharacter()).isTrue();
  }

  @Test
  public void testSpCharNode() {
    TemplateNode template = parseTemplate("{sp}");

    RawTextNode charNode = (RawTextNode) template.getChild(0);
    assertThat(charNode.toSourceString()).isEqualTo("{sp}");
    assertThat(charNode.getRawText()).isEqualTo(" ");
  }

  @Test
  public void testNilCharNode() {
    TemplateNode template = parseTemplate("{nil}");

    RawTextNode charNode = (RawTextNode) template.getChild(0);
    assertThat(charNode.toSourceString()).isEqualTo("{nil}");
    assertThat(charNode.getRawText()).isEmpty();
    assertThat(charNode.isEmpty()).isTrue();
    assertThat(charNode.isNilCommandChar()).isTrue();
  }

  @Test
  public void testCarriageReturnCharNode() {
    TemplateNode template = parseTemplate("{\\r}");

    RawTextNode charNode = (RawTextNode) template.getChild(0);
    assertThat(charNode.toSourceString()).isEqualTo("{\\r}");
    assertThat(charNode.getRawText()).isEqualTo("\r");
  }

  @Test
  public void testNewlineCharNode() {
    TemplateNode template = parseTemplate("{\\n}");

    RawTextNode charNode = (RawTextNode) template.getChild(0);
    assertThat(charNode.toSourceString()).isEqualTo("{\\n}");
    assertThat(charNode.getRawText()).isEqualTo("\n");
  }

  @Test
  public void testLeftBraceCharNode() {
    TemplateNode template = parseTemplate("{lb}");

    RawTextNode charNode = (RawTextNode) template.getChild(0);
    assertThat(charNode.toSourceString()).isEqualTo("{lb}");
    assertThat(charNode.getRawText()).isEqualTo("{");
  }

  @Test
  public void testRightBraceCharNode() {
    TemplateNode template = parseTemplate("{rb}");

    RawTextNode charNode = (RawTextNode) template.getChild(0);
    assertThat(charNode.toSourceString()).isEqualTo("{rb}");
    assertThat(charNode.getRawText()).isEqualTo("}");
  }

  @Test
  public void testNbspCharNode() {
    TemplateNode template = parseTemplate("{nbsp}");

    RawTextNode charNode = (RawTextNode) template.getChild(0);
    assertThat(charNode.toSourceString()).isEqualTo("{nbsp}");
    assertThat(charNode.getRawText()).isEqualTo("\u00A0");
  }

  @Test
  public void testSourceOffsetsMixedLineEndingsAndDiscontinuities() {
    // Long enough (> 64 chars) to trigger lazy line-break indexing, with mixed \n, \r, \r\n,
    // \r\r\n, \r\n\n both before and after the 64-char threshold, plus a discontinuity placed
    // right between \r and \n.
    String segment1 =
        "aa\nbb\rcc\r\n"
            + "a".repeat(70)
            + "\r\n"
            + "bb\r"
            + "ccc\r\r\n"
            + "dddd\r\n\n"
            + "e\n\r"
            + "f";
    String segment2 = "\n" + "g".repeat(90) + "\r\n" + "hh\n" + "i".repeat(75);
    String fullText = segment1 + "\r" + segment2;
    int discIndex = segment1.length() + 1; // points at '\n' right after '\r'
    Point startPoint = Point.create(10, 5);
    Point discPoint = Point.create(50, 3);
    Point endPoint = advanceReference(fullText, discIndex, fullText.length() - 1, discPoint);

    SourceOffsets offsets =
        new SourceOffsets.Builder()
            .add(0, startPoint, Reason.NONE)
            .add(discIndex, discPoint, Reason.WHITESPACE)
            .setEndLocation(endPoint)
            .build(fullText.length(), Reason.NONE);
    RawTextNode node =
        new RawTextNode(
            0, fullText, offsets.getSourceLocation(SourceFilePath.forTest("t.soy")), offsets);

    // Forward pass first exercises the pre-index linear path (<= 64 chars from offset 0), then
    // triggers lazy indexing and exercises forward indexed lookups.
    for (int i = 0; i < fullText.length(); i++) {
      Point expected =
          i < discIndex
              ? advanceReference(fullText, 0, i, startPoint)
              : advanceReference(fullText, discIndex, i, discPoint);
      assertThat(node.locationOf(i)).isEqualTo(expected);
    }

    // Reverse pass verifies the populated line-break index across all indexes, including <= 64.
    for (int i = fullText.length() - 1; i >= 0; i--) {
      Point expected =
          i < discIndex
              ? advanceReference(fullText, 0, i, startPoint)
              : advanceReference(fullText, discIndex, i, discPoint);
      assertThat(node.locationOf(i)).isEqualTo(expected);
    }

    // Verify substring locations across single-segment, boundary, and cross-discontinuity ranges.
    int[] starts = {
      0, 1, 79, 80, 81, discIndex - 1, discIndex, discIndex + 1, fullText.length() - 10
    };
    for (int s : starts) {
      for (int e : new int[] {s + 1, Math.min(fullText.length(), s + 85), fullText.length()}) {
        if (s < e) {
          RawTextNode sub = node.substring(1, s, e);
          assertThat(sub.getRawText()).isEqualTo(fullText.substring(s, e));
          assertThat(sub.getSourceLocation().getBeginPoint()).isEqualTo(node.locationOf(s));
          assertThat(sub.getSourceLocation().getEndPoint()).isEqualTo(node.locationOf(e - 1));
        }
      }
    }
  }

  @Test
  public void testSourceOffsetsLongSingleLine() {
    // Long enough (> 64 chars) with 0 line breaks to cover EMPTY_INT_ARRAY indexing.
    String text = "x".repeat(100);
    Point startPoint = Point.create(3, 7);
    Point endPoint = advanceReference(text, 0, text.length() - 1, startPoint);
    SourceOffsets offsets =
        new SourceOffsets.Builder()
            .add(0, startPoint, Reason.NONE)
            .setEndLocation(endPoint)
            .build(text.length(), Reason.NONE);
    RawTextNode node =
        new RawTextNode(
            0, text, offsets.getSourceLocation(SourceFilePath.forTest("t.soy")), offsets);

    for (int i = 0; i < text.length(); i++) {
      assertThat(node.locationOf(i)).isEqualTo(advanceReference(text, 0, i, startPoint));
    }
    for (int i = text.length() - 1; i >= 0; i--) {
      assertThat(node.locationOf(i)).isEqualTo(advanceReference(text, 0, i, startPoint));
    }
    RawTextNode sub = node.substring(1, 10, 90);
    assertThat(sub.getRawText()).isEqualTo(text.substring(10, 90));
    assertThat(sub.getSourceLocation().getBeginPoint()).isEqualTo(Point.create(3, 17));
    assertThat(sub.getSourceLocation().getEndPoint()).isEqualTo(Point.create(3, 96));
  }

  @Test
  public void testSourceOffsetsManyLineBreaks() {
    // More than 16 line breaks (and > 64 chars) to cover lineEnds array resizing.
    StringBuilder sb = new StringBuilder();
    for (int line = 0; line < 35; line++) {
      sb.append("line").append(line);
      if (line % 3 == 0) {
        sb.append("\r\n");
      } else if (line % 3 == 1) {
        sb.append('\r');
      } else {
        sb.append('\n');
      }
    }
    String text = sb.toString();
    Point startPoint = Point.create(1, 1);
    Point endPoint = advanceReference(text, 0, text.length() - 1, startPoint);
    SourceOffsets offsets =
        new SourceOffsets.Builder()
            .add(0, startPoint, Reason.NONE)
            .setEndLocation(endPoint)
            .build(text.length(), Reason.NONE);
    RawTextNode node =
        new RawTextNode(
            0, text, offsets.getSourceLocation(SourceFilePath.forTest("t.soy")), offsets);

    for (int i = 0; i < text.length(); i++) {
      assertThat(node.locationOf(i)).isEqualTo(advanceReference(text, 0, i, startPoint));
    }
    for (int i = text.length() - 1; i >= 0; i--) {
      assertThat(node.locationOf(i)).isEqualTo(advanceReference(text, 0, i, startPoint));
    }
  }

  private static Point advanceReference(String text, int start, int target, Point startPoint) {
    int line = startPoint.line();
    int col = startPoint.column();
    for (int i = start; i < target; i++) {
      char c = text.charAt(i);
      if (c == '\n') {
        line++;
        col = 1;
      } else if (c == '\r') {
        if (i + 1 < text.length() && text.charAt(i + 1) == '\n') {
          i++;
        }
        line++;
        col = 1;
      } else {
        col++;
      }
    }
    return Point.create(line, col);
  }

  /** Parses the given input as a template content. */
  private static TemplateNode parseTemplate(String input) {
    String soyFile =
        Joiner.on('\n')
            .join("{namespace ns}", "", "{template t stricthtml=\"false\"}", input, "{/template}");
    SoyFileNode node =
        new SoyFileParser(
                new IncrementingIdGenerator(),
                new StringReader(soyFile),
                SourceFilePath.forTest("test.soy"),
                ErrorReporter.exploding())
            .parseSoyFile();
    if (node != null) {
      return (TemplateNode) node.getChild(0);
    }
    return null;
  }
}
