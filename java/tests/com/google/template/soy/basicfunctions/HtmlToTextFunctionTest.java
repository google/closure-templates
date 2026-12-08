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

package com.google.template.soy.basicfunctions;

import static com.google.common.truth.Truth.assertThat;

import com.google.template.soy.data.SanitizedContent;
import com.google.template.soy.data.SanitizedContents;
import com.google.template.soy.data.SoyValue;
import com.google.template.soy.plugin.java.restricted.testing.SoyJavaSourceFunctionTester;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class HtmlToTextFunctionTest {
  private static final String HTML = "a<br>b";
  private static final String TEXT = "a\nb";

  @Test
  public void testComputeForJavaSource() {
    HtmlToTextFunction htmlToTextFunction = new HtmlToTextFunction();
    SoyJavaSourceFunctionTester tester = new SoyJavaSourceFunctionTester(htmlToTextFunction);
    SoyValue html = SanitizedContents.constantHtml(HTML);
    assertThat(tester.callFunction(html)).isEqualTo(TEXT);
    assertThat(tester.callFunction(TEXT)).isEqualTo(TEXT);
  }

  @Test
  public void testWhiteSpaceStyleAndComments() {
    HtmlToTextFunction htmlToTextFunction = new HtmlToTextFunction();
    SoyJavaSourceFunctionTester tester = new SoyJavaSourceFunctionTester(htmlToTextFunction);
    assertThat(
            tester.callFunction(
                SanitizedContents.constantHtml(
                    "<span style=\"color: red; white-space: pre-wrap\">a  b</span>")))
        .isEqualTo("a  b");
    assertThat(
            tester.callFunction(
                SanitizedContents.constantHtml(
                    "<pre><span style=\"white-space: normal\">a  b</span></pre>")))
        .isEqualTo("a b\n");
    assertThat(
            tester.callFunction(
                SanitizedContents.constantHtml(
                    "<span style=\"white-space: break-spaces\">a  b</span>")))
        .isEqualTo("a  b");
    assertThat(
            tester.callFunction(
                SanitizedContents.constantHtml(
                    "<span data-style=\"white-space: pre\">a  b</span>")))
        .isEqualTo("a b");
    assertThat(
            tester.callFunction(
                SanitizedContents.constantHtml(
                    "<span title=\"style='white-space: pre'\">a  b</span>")))
        .isEqualTo("a b");
    assertThat(tester.callFunction(SanitizedContents.constantHtml("a<!-- b -- c -->c")))
        .isEqualTo("ac");
    assertThat(tester.callFunction(SanitizedContents.constantHtml("a<!--\nb\n-->c")))
        .isEqualTo("ac");
    assertThat(tester.callFunction(SanitizedContents.constantHtml("a<!--\n'b -->c")))
        .isEqualTo("a<!-- 'b -->c");
    assertThat(tester.callFunction(SanitizedContents.constantHtml("<a \" > <b>c</b>")))
        .isEqualTo("<a \" > c");
    assertThat(
            tester.callFunction(
                SanitizedContents.constantHtml(
                    "<span style style=\"white-space: pre\">a  b</span>")))
        .isEqualTo("a  b");
    assertThat(
            tester.callFunction(
                SanitizedContents.constantHtml("<pre><span style=\"\">a  b</span></pre>")))
        .isEqualTo("a  b\n");
    assertThat(
            tester.callFunction(
                SanitizedContents.constantHtml(
                    "<span title='a\\b' style='white-space: pre'>a  b</span>")))
        .isEqualTo("a  b");
  }

  @Test
  public void testRedosResistance() {
    HtmlToTextFunction htmlToTextFunction = new HtmlToTextFunction();
    SoyJavaSourceFunctionTester tester = new SoyJavaSourceFunctionTester(htmlToTextFunction);

    SanitizedContent spaces = repeatHtml(SanitizedContents.constantHtml(" "), 5000);
    assertThat(
            tester.callFunction(
                SanitizedContents.concatHtml(
                    SanitizedContents.constantHtml("<div style=\""),
                    spaces,
                    SanitizedContents.constantHtml("\">a  b</div>"))))
        .isEqualTo("a b\n");
    assertThat(
            tester.callFunction(
                SanitizedContents.concatHtml(
                    SanitizedContents.constantHtml("<div style=\"color:red;"),
                    spaces,
                    SanitizedContents.constantHtml("\">a  b</div>"))))
        .isEqualTo("a b\n");
    assertThat(
            tester.callFunction(
                SanitizedContents.concatHtml(
                    SanitizedContents.constantHtml("<div style=\""),
                    repeatHtml(SanitizedContents.constantHtml(" :"), 2500),
                    SanitizedContents.constantHtml("\">a  b</div>"))))
        .isEqualTo("a b\n");
    assertThat(
            tester.callFunction(
                SanitizedContents.concatHtml(
                    SanitizedContents.constantHtml("<div "),
                    repeatHtml(SanitizedContents.constantHtml("a"), 20000),
                    SanitizedContents.constantHtml("=>a  b</div>"))))
        .isEqualTo("a b\n");

    SanitizedContent unclosedTags = repeatHtml(SanitizedContents.constantHtml("<a "), 10000);
    assertThat(
            tester.callFunction(
                SanitizedContents.concatHtml(unclosedTags, SanitizedContents.constantHtml("text"))))
        .isEqualTo("<a ".repeat(10000) + "text");

    SanitizedContent unclosedComments = repeatHtml(SanitizedContents.constantHtml("<!-- "), 10000);
    assertThat(
            tester.callFunction(
                SanitizedContents.concatHtml(
                    unclosedComments, SanitizedContents.constantHtml("text"))))
        .isEqualTo("<!-- ".repeat(10000) + "text");

    SanitizedContent unclosedQuotedTags =
        SanitizedContents.concatHtml(
            repeatHtml(SanitizedContents.constantHtml("<a \""), 5001),
            SanitizedContents.constantHtml(">text"));
    assertThat(tester.callFunction(unclosedQuotedTags)).isEqualTo("<a \"text");

    SanitizedContent oddQuotesBeforeTag =
        SanitizedContents.concatHtml(
            repeatHtml(SanitizedContents.constantHtml("<a \""), 5001),
            SanitizedContents.constantHtml("<b>text</b>"));
    assertThat(tester.callFunction(oddQuotesBeforeTag)).isEqualTo("<a \"text");

    SanitizedContent mixedUnclosedQuotes =
        SanitizedContents.concatHtml(
            repeatHtml(SanitizedContents.constantHtml("<a \""), 5000),
            repeatHtml(SanitizedContents.constantHtml("<b '"), 5001),
            SanitizedContents.constantHtml(">text"));
    assertThat(tester.callFunction(mixedUnclosedQuotes))
        .isEqualTo("<a \"".repeat(5000) + "<b 'text");

    SanitizedContent unmatchedLtWithTrailingGt =
        SanitizedContents.concatHtml(
            repeatHtml(SanitizedContents.constantHtml("< "), 200000),
            SanitizedContents.constantHtml(">"));
    assertThat(tester.callFunction(unmatchedLtWithTrailingGt)).isEqualTo("< ".repeat(200000) + ">");
  }

  private static SanitizedContent repeatHtml(SanitizedContent part, int count) {
    SanitizedContent[] parts = new SanitizedContent[count];
    Arrays.fill(parts, part);
    return SanitizedContents.concatHtml(parts);
  }
}
