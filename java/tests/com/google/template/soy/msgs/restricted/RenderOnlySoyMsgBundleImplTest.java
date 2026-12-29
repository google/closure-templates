/*
 * Copyright 2013 Google Inc.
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

package com.google.template.soy.msgs.restricted;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableList;
import com.google.template.soy.msgs.GrammaticalGender;
import com.google.template.soy.msgs.SoyMsgBundle;
import com.google.template.soy.msgs.restricted.RenderOnlySoyMsgBundleImpl.RenderOnlySoyMsg;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 * Unit tests for RenderOnlySoyMsgBundleImpl.
 */
@RunWith(JUnit4.class)
public class RenderOnlySoyMsgBundleImplTest {

  public static final String LOCALE = "xx";

  private ImmutableList<SoyMsg> testMessages;

  private SoyMsgBundle bundle;

  /** Creates a text-only message. */
  private SoyMsg createSimpleMsg(long id) {
    return SoyMsg.builder()
        .setId(id)
        .setLocaleString(LOCALE)
        .setIsPlrselMsg(false)
        .setParts(ImmutableList.of(SoyMsgRawTextPart.of("Message #" + id)))
        .build();
  }

  /** Creates a message with two parts. */
  private SoyMsg createMessageWithPlaceholder(long id) {
    return SoyMsg.builder()
        .setId(id)
        .setLocaleString(LOCALE)
        .setIsPlrselMsg(false)
        .setParts(
            ImmutableList.of(
                SoyMsgRawTextPart.of("Message"), new SoyMsgPlaceholderPart("ph_" + id)))
        .build();
  }

  /** Creates a message that has a select. */
  private SoyMsg createSelectMsg(long id) {
    return SoyMsg.builder()
        .setId(id)
        .setLocaleString(LOCALE)
        .setIsPlrselMsg(true)
        .setParts(
            ImmutableList.of(
                new SoyMsgSelectPart(
                    "varname",
                    ImmutableList.of(
                        SoyMsgPart.Case.create(
                            "male", ImmutableList.of(SoyMsgRawTextPart.of("Male message " + id))),
                        SoyMsgPart.Case.create(
                            "female",
                            ImmutableList.of(SoyMsgRawTextPart.of("Female message " + id)))))))
        .build();
  }

  /** Creates a message with a gender part. */
  private SoyMsg createGenderMsg(long id) {
    return SoyMsg.builder()
        .setId(id)
        .setLocaleString(LOCALE)
        .setIsPlrselMsg(true)
        .setParts(
            ImmutableList.of(
                new SoyMsgViewerGrammaticalGenderPart(
                    ImmutableList.of(
                        SoyMsgPart.Case.create(
                            GrammaticalGender.MASCULINE,
                            ImmutableList.of(SoyMsgRawTextPart.of("Male message " + id))),
                        SoyMsgPart.Case.create(
                            GrammaticalGender.FEMININE,
                            ImmutableList.of(SoyMsgRawTextPart.of("Female message " + id))),
                        SoyMsgPart.Case.create(
                            GrammaticalGender.OTHER,
                            ImmutableList.of(SoyMsgRawTextPart.of("Other message " + id)))))))
        .build();
  }

  @Before
  public void setUp() throws Exception {

    testMessages =
        ImmutableList.of(
            createSimpleMsg(314),
            createSimpleMsg(159),
            createSimpleMsg(265),
            createSimpleMsg(358),
            createSimpleMsg(979),
            createMessageWithPlaceholder(323),
            createMessageWithPlaceholder(846),
            createMessageWithPlaceholder(264),
            createSelectMsg(832),
            createSelectMsg(791),
            createSelectMsg(6065559473112027469L),
            createGenderMsg(123L));
    bundle =
        new RenderOnlySoyMsgBundleImpl(
            new RenderOnlyMsgIndex(),
            LOCALE,
            testMessages.stream().map(RenderOnlySoyMsg::create).collect(toImmutableList()));
  }

  @Test
  public void testBasic() {
    assertThat(bundle.getLocaleString()).isEqualTo(LOCALE);
    assertThat(bundle.isRtl()).isFalse();
    assertThat(bundle.getNumMsgs()).isEqualTo(testMessages.size());
  }

  @Test
  public void testIsRtl() {
    var index = new RenderOnlyMsgIndex();
    assertThat(new RenderOnlySoyMsgBundleImpl(index, "ar", ImmutableList.of()).isRtl()).isTrue();
    assertThat(new RenderOnlySoyMsgBundleImpl(index, "iw", ImmutableList.of()).isRtl()).isTrue();
    assertThat(new RenderOnlySoyMsgBundleImpl(index, "fr", ImmutableList.of()).isRtl()).isFalse();
    assertThat(new RenderOnlySoyMsgBundleImpl(index, "en", ImmutableList.of()).isRtl()).isFalse();
  }

  @Test
  public void testGetMsg() {
    for (SoyMsg message : testMessages) {
      SoyMsg actual = bundle.getMsg(message.getId());
      assertThat(actual).isEqualTo(message);
    }
  }

  @Test
  public void testIterator() {
    List<SoyMsg> actualMessages = new ArrayList<>();
    long lastId = -1;
    for (SoyMsg message : bundle) {
      actualMessages.add(message);
      assertWithMessage("Messages should be in ID order.").that(message.getId() > lastId).isTrue();
      lastId = message.getId();
    }
    // Test the size first, to protect against dupes.
    assertThat(actualMessages).hasSize(testMessages.size());
    assertThat((int) actualMessages.stream().distinct().count()).isEqualTo(testMessages.size());
    // Now assert they contain the same messages.
    assertThat(actualMessages).containsExactlyElementsIn(testMessages);
  }

  @Test
  public void testCopy() {
    // Take advantage of the fact that SoyMsgBundle actually implements Iterable<SoyMsg>.
    SoyMsgBundle copy = new RenderOnlySoyMsgBundleImpl(new RenderOnlyMsgIndex(), LOCALE, bundle);
    assertThat(copy.getLocaleString()).isEqualTo(LOCALE);
    assertThat(bundle).hasSize(testMessages.size());
    assertThat(copy).containsExactlyElementsIn(bundle).inOrder();
  }

  @Test
  @SuppressWarnings("ReturnValueIgnored")
  public void testEmptyBundlesDontOverAllocate() {
    // Prior issue introduced the possibility of mistaken large allocations for empty bundles.
    // This tries to OOM the test in the presence of such issues.
    IntStream.range(1, 10000)
        .mapToObj(
            i -> new RenderOnlySoyMsgBundleImpl(new RenderOnlyMsgIndex(), "fr", ImmutableList.of()))
        .collect(toImmutableList());
  }

  @Test
  public void testEmptyBundlesGetMsgReturnsNull() {
    assertThat(
            new RenderOnlySoyMsgBundleImpl(new RenderOnlyMsgIndex(), "fr", ImmutableList.of())
                .getMsg(123L))
        .isNull();
  }

  @Test
  public void testLargerBundle() {
    // Tests the hash table behavior.
    ImmutableList<SoyMsg> msgs =
        IntStream.range(1, 10000).mapToObj(this::createSimpleMsg).collect(toImmutableList());
    SoyMsgBundle largeBundle =
        new RenderOnlySoyMsgBundleImpl(
            new RenderOnlyMsgIndex(),
            LOCALE,
            msgs.stream().map(RenderOnlySoyMsg::create).collect(toImmutableList()));
    for (var msg : msgs) {
      assertThat(largeBundle.getMsg(msg.getId())).isEqualTo(msg);
    }
  }

  @Test
  public void dropsUnsupportedIcuMessages() {
    var bundle =
        new RenderOnlySoyMsgBundleImpl(
            new RenderOnlyMsgIndex(),
            LOCALE,
            new SoyMsgBundleImpl(
                LOCALE,
                ImmutableList.of(
                    SoyMsg.builder()
                        .setId(1)
                        .setLocaleString(LOCALE)
                        .setIsPlrselMsg(true)
                        .setParts(
                            ImmutableList.of(
                                new SoyMsgSelectPart(
                                    "varname",
                                    ImmutableList.of(
                                        SoyMsgPart.Case.create(
                                            "male",
                                            ImmutableList.of(SoyMsgRawTextPart.of("Male message"))),
                                        SoyMsgPart.Case.create(
                                            "female",
                                            ImmutableList.of(
                                                SoyMsgRawTextPart.of("Female message"))))),
                                new SoyMsgSelectPart(
                                    "varname",
                                    ImmutableList.of(
                                        SoyMsgPart.Case.create(
                                            "male",
                                            ImmutableList.of(SoyMsgRawTextPart.of("Male message"))),
                                        SoyMsgPart.Case.create(
                                            "female",
                                            ImmutableList.of(
                                                SoyMsgRawTextPart.of("Female message")))))))
                        .build())));
    assertThat(bundle.getMsg(1)).isNull();
    assertThat(bundle.getNumMsgs()).isEqualTo(0);
  }

  // Tests a bug where the message index contained a mapping for a message that one bundle didn't
  // have.
  @Test
  public void testOutOfRangeMiss() {
    var index = new RenderOnlyMsgIndex();
    SoyMsgBundle smallBundle =
        new RenderOnlySoyMsgBundleImpl(
            index,
            LOCALE,
            IntStream.range(0, 2)
                .mapToObj(this::createSimpleMsg)
                .map(RenderOnlySoyMsg::create)
                .collect(toImmutableList()));
    SoyMsgBundle largeBundle =
        new RenderOnlySoyMsgBundleImpl(
            index,
            LOCALE,
            IntStream.range(2, 10)
                .mapToObj(this::createSimpleMsg)
                .map(RenderOnlySoyMsg::create)
                .collect(toImmutableList()));
    assertThat(smallBundle.getMsg(9L)).isNull();
    assertThat(largeBundle.getMsg(9L)).isEqualTo(createSimpleMsg(9L));
  }

  @Test
  public void testViewerGender() {
    SoyMsgRawParts parts = bundle.getMsgPartsForRendering(123L, GrammaticalGender.UNSPECIFIED);
    assertThat(parts.toSoyMsgParts()).containsExactly(SoyMsgRawTextPart.of("Other message 123"));

    assertThat(bundle.getBasicTranslation(123L, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Other message 123");

    parts = bundle.getMsgPartsForRendering(123L, GrammaticalGender.FEMININE);
    assertThat(parts.toSoyMsgParts()).containsExactly(SoyMsgRawTextPart.of("Female message 123"));

    assertThat(bundle.getBasicTranslation(123L, GrammaticalGender.FEMININE))
        .isEqualTo("Female message 123");

    parts = bundle.getMsgPartsForRendering(123L, GrammaticalGender.MASCULINE);
    assertThat(parts.toSoyMsgParts()).containsExactly(SoyMsgRawTextPart.of("Male message 123"));

    assertThat(bundle.getBasicTranslation(123L, GrammaticalGender.MASCULINE))
        .isEqualTo("Male message 123");
  }

  private static SoyMsg createPlrselMsg(long id, SoyMsgPart... parts) {
    return SoyMsg.builder()
        .setId(id)
        .setLocaleString(LOCALE)
        .setIsPlrselMsg(true)
        .setParts(ImmutableList.copyOf(parts))
        .build();
  }

  private static RenderOnlySoyMsgBundleImpl createBundleFromRawMsgs(SoyMsg... msgs) {
    return new RenderOnlySoyMsgBundleImpl(
        new RenderOnlyMsgIndex(), LOCALE, new SoyMsgBundleImpl(LOCALE, ImmutableList.copyOf(msgs)));
  }

  private static SoyMsgViewerGrammaticalGenderPart createSimpleGenderPart() {
    return new SoyMsgViewerGrammaticalGenderPart(
        ImmutableList.of(
            SoyMsgPart.Case.create(
                GrammaticalGender.OTHER, ImmutableList.of(SoyMsgRawTextPart.of("Other")))));
  }

  private static SoyMsgPluralPart createSimplePluralPart() {
    return new SoyMsgPluralPart(
        "count",
        0,
        ImmutableList.of(
            SoyMsgPart.Case.create(
                SoyMsgPluralCaseSpec.forType(SoyMsgPluralCaseSpec.Type.OTHER),
                ImmutableList.of(SoyMsgRawTextPart.of("items")))));
  }

  private static SoyMsgSelectPart createSimpleSelectPart() {
    return new SoyMsgSelectPart(
        "varname",
        ImmutableList.of(
            SoyMsgPart.Case.create("a", ImmutableList.of(SoyMsgRawTextPart.of("value")))));
  }

  @Test
  public void getBasicTranslation_simpleMessage_returnsText() {
    assertThat(bundle.getBasicTranslation(314L, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #314");
    assertThat(bundle.getBasicTranslation(314L, GrammaticalGender.FEMININE))
        .isEqualTo("Message #314");
  }

  @Test
  public void getBasicTranslation_missingId_returnsNull() {
    assertThat(bundle.getBasicTranslation(999999L, GrammaticalGender.UNSPECIFIED)).isNull();
  }

  @Test
  public void getBasicTranslation_genderMessage_fallsBackToOtherAndFirstCase() {
    assertThat(bundle.getBasicTranslation(123L, GrammaticalGender.NEUTER))
        .isEqualTo("Other message 123");

    SoyMsg noOtherGenderMsg =
        createPlrselMsg(
            456L,
            new SoyMsgViewerGrammaticalGenderPart(
                ImmutableList.of(
                    SoyMsgPart.Case.create(
                        GrammaticalGender.FEMININE,
                        ImmutableList.of(SoyMsgRawTextPart.of("Female only"))),
                    SoyMsgPart.Case.create(
                        GrammaticalGender.MASCULINE,
                        ImmutableList.of(SoyMsgRawTextPart.of("Male only"))))));
    SoyMsgBundle genderBundle = createBundleFromRawMsgs(noOtherGenderMsg);

    assertThat(genderBundle.getBasicTranslation(456L, GrammaticalGender.FEMININE))
        .isEqualTo("Female only");
    assertThat(genderBundle.getBasicTranslation(456L, GrammaticalGender.MASCULINE))
        .isEqualTo("Male only");
    assertThat(genderBundle.getBasicTranslation(456L, GrammaticalGender.NEUTER))
        .isEqualTo("Female only");
  }

  @Test
  public void getBasicTranslation_multiPartMessage_returnsFirstTextPart() {
    assertThat(bundle.getBasicTranslation(323L, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message");
  }

  @Test
  public void getBasicTranslation_selectMessage_throwsClassCastException() {
    assertThrows(
        ClassCastException.class,
        () -> bundle.getBasicTranslation(832L, GrammaticalGender.UNSPECIFIED));
  }

  @Test
  public void getMsgPartsForRendering_missingId_returnsNull() {
    assertThat(bundle.getMsgPartsForRendering(999999L, GrammaticalGender.UNSPECIFIED)).isNull();
    assertThat(
            new RenderOnlySoyMsgBundleImpl(new RenderOnlyMsgIndex(), LOCALE, ImmutableList.of())
                .getMsgPartsForRendering(123L, GrammaticalGender.FEMININE))
        .isNull();
  }

  @Test
  public void isValidMsgPartsForSoyRendering_emptyTopLevel_returnsFalse() {
    assertThat(RenderOnlySoyMsgBundleImpl.isValidMsgPartsForSoyRendering(ImmutableList.of()))
        .isFalse();
  }

  @Test
  public void dropsGenderPartCombinedWithOtherParts() {
    SoyMsgViewerGrammaticalGenderPart validGenderPart = createSimpleGenderPart();
    var filteredBundle =
        createBundleFromRawMsgs(
            createPlrselMsg(1L, SoyMsgRawTextPart.of("Prefix "), validGenderPart),
            createPlrselMsg(2L, validGenderPart, SoyMsgRawTextPart.of(" Suffix")),
            createPlrselMsg(3L, validGenderPart, validGenderPart));

    assertThat(filteredBundle.getMsg(1L)).isNull();
    assertThat(filteredBundle.getMsg(2L)).isNull();
    assertThat(filteredBundle.getMsg(3L)).isNull();
    assertThat(filteredBundle.getNumMsgs()).isEqualTo(0);
  }

  @Test
  public void dropsGenderPartWithEmptyCasesOrEmptyCaseParts() {
    SoyMsg emptyCases =
        createPlrselMsg(1L, new SoyMsgViewerGrammaticalGenderPart(ImmutableList.of()));
    SoyMsg emptyCaseParts =
        createPlrselMsg(
            2L,
            new SoyMsgViewerGrammaticalGenderPart(
                ImmutableList.of(
                    SoyMsgPart.Case.create(GrammaticalGender.OTHER, ImmutableList.of()))));

    var filteredBundle = createBundleFromRawMsgs(emptyCases, emptyCaseParts);

    assertThat(filteredBundle.getMsg(1L)).isNull();
    assertThat(filteredBundle.getMsg(2L)).isNull();
    assertThat(filteredBundle.getNumMsgs()).isEqualTo(0);
  }

  @Test
  public void dropsGenderPartWithNullCaseSpec() {
    SoyMsg allNullSpec =
        createPlrselMsg(
            1L,
            new SoyMsgViewerGrammaticalGenderPart(
                ImmutableList.of(
                    SoyMsgPart.Case.create(
                        null, ImmutableList.of(SoyMsgRawTextPart.of("Default"))))));
    SoyMsg mixedNullSpec =
        createPlrselMsg(
            2L,
            new SoyMsgViewerGrammaticalGenderPart(
                ImmutableList.of(
                    SoyMsgPart.Case.create(null, ImmutableList.of(SoyMsgRawTextPart.of("Default"))),
                    SoyMsgPart.Case.create(
                        GrammaticalGender.MASCULINE,
                        ImmutableList.of(SoyMsgRawTextPart.of("Male"))))));

    var filteredBundle = createBundleFromRawMsgs(allNullSpec, mixedNullSpec);

    assertThat(filteredBundle.getMsg(1L)).isNull();
    assertThat(filteredBundle.getMsg(2L)).isNull();
    assertThat(filteredBundle.getNumMsgs()).isEqualTo(0);
  }

  @Test
  public void dropsGenderPartWithInvalidNestedCase() {
    SoyMsg invalidNestedCase =
        createPlrselMsg(
            1L,
            new SoyMsgViewerGrammaticalGenderPart(
                ImmutableList.of(
                    SoyMsgPart.Case.create(
                        GrammaticalGender.OTHER,
                        ImmutableList.of(
                            SoyMsgRawTextPart.of("Prefix "), createSimplePluralPart())))));

    var filteredBundle = createBundleFromRawMsgs(invalidNestedCase);

    assertThat(filteredBundle.getMsg(1L)).isNull();
    assertThat(filteredBundle.getNumMsgs()).isEqualTo(0);
  }

  @Test
  public void dropsNestedGenderParts() {
    SoyMsgViewerGrammaticalGenderPart validGenderPart = createSimpleGenderPart();
    SoyMsgPluralPart pluralContainingGender =
        new SoyMsgPluralPart(
            "count",
            0,
            ImmutableList.of(
                SoyMsgPart.Case.create(
                    SoyMsgPluralCaseSpec.forType(SoyMsgPluralCaseSpec.Type.OTHER),
                    ImmutableList.of(validGenderPart))));
    SoyMsg nestedGenderInGender =
        createPlrselMsg(
            1L,
            new SoyMsgViewerGrammaticalGenderPart(
                ImmutableList.of(
                    SoyMsgPart.Case.create(
                        GrammaticalGender.OTHER, ImmutableList.of(validGenderPart)))));
    SoyMsg nestedGenderInSelect =
        createPlrselMsg(
            2L,
            new SoyMsgSelectPart(
                "varname",
                ImmutableList.of(SoyMsgPart.Case.create("a", ImmutableList.of(validGenderPart)))));
    SoyMsg nestedGenderInPlural = createPlrselMsg(3L, pluralContainingGender);
    SoyMsg genderContainingPluralContainingGender =
        createPlrselMsg(
            4L,
            new SoyMsgViewerGrammaticalGenderPart(
                ImmutableList.of(
                    SoyMsgPart.Case.create(
                        GrammaticalGender.OTHER, ImmutableList.of(pluralContainingGender)))));

    var filteredBundle =
        createBundleFromRawMsgs(
            nestedGenderInGender,
            nestedGenderInSelect,
            nestedGenderInPlural,
            genderContainingPluralContainingGender);

    assertThat(filteredBundle.getMsg(1L)).isNull();
    assertThat(filteredBundle.getMsg(2L)).isNull();
    assertThat(filteredBundle.getMsg(3L)).isNull();
    assertThat(filteredBundle.getMsg(4L)).isNull();
    assertThat(filteredBundle.getNumMsgs()).isEqualTo(0);
  }

  @Test
  public void acceptsValidGenderPartWithPluralOrSelectCase() {
    SoyMsgPluralPart validPluralPart = createSimplePluralPart();
    SoyMsgSelectPart validSelectPart = createSimpleSelectPart();
    SoyMsg genderWithPlural =
        createPlrselMsg(
            1L,
            new SoyMsgViewerGrammaticalGenderPart(
                ImmutableList.of(
                    SoyMsgPart.Case.create(
                        GrammaticalGender.OTHER, ImmutableList.of(validPluralPart)))));
    SoyMsg genderWithSelect =
        createPlrselMsg(
            2L,
            new SoyMsgViewerGrammaticalGenderPart(
                ImmutableList.of(
                    SoyMsgPart.Case.create(
                        GrammaticalGender.OTHER, ImmutableList.of(validSelectPart)))));

    var filteredBundle = createBundleFromRawMsgs(genderWithPlural, genderWithSelect);

    assertThat(filteredBundle.getMsg(1L)).isEqualTo(genderWithPlural);
    assertThat(
            filteredBundle
                .getMsgPartsForRendering(1L, GrammaticalGender.UNSPECIFIED)
                .toSoyMsgParts())
        .containsExactly(validPluralPart);
    assertThat(filteredBundle.getMsg(2L)).isEqualTo(genderWithSelect);
    assertThat(
            filteredBundle
                .getMsgPartsForRendering(2L, GrammaticalGender.UNSPECIFIED)
                .toSoyMsgParts())
        .containsExactly(validSelectPart);
    assertThat(filteredBundle.getNumMsgs()).isEqualTo(2);
  }
}
