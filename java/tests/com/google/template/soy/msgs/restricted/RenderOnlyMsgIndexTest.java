/*
 * Copyright 2024 Google Inc.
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
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableList;
import com.google.template.soy.msgs.GrammaticalGender;
import com.google.template.soy.msgs.restricted.RenderOnlySoyMsgBundleImpl.RenderOnlySoyMsg;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class RenderOnlyMsgIndexTest {

  /** Creates a text-only message. */
  private RenderOnlySoyMsg createSimpleMsg(long id) {
    return RenderOnlySoyMsg.create(id, SoyMsgRawParts.of("Message #" + id));
  }

  @Test
  public void testBasic() {
    var index = new RenderOnlyMsgIndex();
    var ids =
        ImmutableList.of(
            createSimpleMsg(1),
            createSimpleMsg(2),
            createSimpleMsg(3),
            createSimpleMsg(4),
            createSimpleMsg(5));
    var accessor = index.buildAccessor(ids);
    assertThat(accessor.getBasicTranslation(1, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #1");
    assertThat(accessor.getBasicTranslation(2, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #2");
    assertThat(accessor.getBasicTranslation(3, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #3");
    assertThat(accessor.getBasicTranslation(4, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #4");
    assertThat(accessor.getBasicTranslation(5, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #5");
  }

  @Test
  public void testMultipleRounds() {
    var index = new RenderOnlyMsgIndex();
    var ids =
        ImmutableList.of(
            createSimpleMsg(1),
            createSimpleMsg(2),
            createSimpleMsg(3),
            createSimpleMsg(4),
            createSimpleMsg(5));

    var accessor1 = index.buildAccessor(ids.subList(0, 3));
    var accessor2 = index.buildAccessor(ids.subList(0, 5));

    assertThat(accessor1.getBasicTranslation(1, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #1");
    assertThat(accessor1.getBasicTranslation(2, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #2");
    assertThat(accessor1.getBasicTranslation(3, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #3");
    assertThat(accessor1.getBasicTranslation(4, GrammaticalGender.UNSPECIFIED)).isNull();
    assertThat(accessor1.getBasicTranslation(5, GrammaticalGender.UNSPECIFIED)).isNull();

    assertThat(accessor2.getBasicTranslation(1, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #1");
    assertThat(accessor2.getBasicTranslation(2, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #2");
    assertThat(accessor2.getBasicTranslation(3, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #3");
    assertThat(accessor2.getBasicTranslation(4, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #4");
    assertThat(accessor2.getBasicTranslation(5, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #5");
  }

  // force some collisions to test our recovering algorithm
  @Test
  public void testCollisions() {

    // With a size of 2 the table will be 4 slots. so we will have a collision at index 0.
    var accessor =
        new RenderOnlyMsgIndex()
            .buildAccessor(ImmutableList.of(createSimpleMsg(0), createSimpleMsg(4)));

    assertThat(accessor.getBasicTranslation(0, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #0");
    assertThat(accessor.getBasicTranslation(4, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #4");

    // With a size of 4 the table will be 8 slots. so we will have collisions at index 0 and 1, but
    // the collisions at 0 will override the collisions at 1.
    accessor =
        new RenderOnlyMsgIndex()
            .buildAccessor(
                ImmutableList.of(
                    createSimpleMsg(0),
                    createSimpleMsg(1),
                    createSimpleMsg(8),
                    createSimpleMsg(9)));
    assertThat(accessor.getBasicTranslation(0, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #0");
    assertThat(accessor.getBasicTranslation(1, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #1");
    assertThat(accessor.getBasicTranslation(8, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #8");
    assertThat(accessor.getBasicTranslation(9, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #9");

    // With a size of 8 the table will be 16 slots. so we will have collisions at indices 0, 1, and
    // 2, and 3. but there will be so many collisions that almost everything ends up in the wrong
    // spot.
    accessor =
        new RenderOnlyMsgIndex()
            .buildAccessor(
                ImmutableList.of(
                    createSimpleMsg(0),
                    createSimpleMsg(1),
                    createSimpleMsg(2),
                    createSimpleMsg(3),
                    createSimpleMsg(16),
                    createSimpleMsg(17),
                    createSimpleMsg(18),
                    createSimpleMsg(19)));
    assertThat(accessor.getBasicTranslation(0, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #0");
    assertThat(accessor.getBasicTranslation(1, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #1");
    assertThat(accessor.getBasicTranslation(2, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #2");
    assertThat(accessor.getBasicTranslation(3, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #3");
    assertThat(accessor.getBasicTranslation(16, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #16");
    assertThat(accessor.getBasicTranslation(17, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #17");
    assertThat(accessor.getBasicTranslation(18, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #18");
    assertThat(accessor.getBasicTranslation(19, GrammaticalGender.UNSPECIFIED))
        .isEqualTo("Message #19");
  }

  // Repro test for a bug where we raced constructing a table and miscalculated the size of the
  // table.
  @Test
  public void testRaceCondition() throws Exception {
    var index = new RenderOnlyMsgIndex();
    var ids = IntStream.range(0, 10000).mapToObj(this::createSimpleMsg).collect(toImmutableList());

    var executor = Executors.newFixedThreadPool(5);
    try {
      var futures =
          IntStream.range(0, 5)
              .mapToObj(i -> executor.submit(() -> index.buildAccessor(ids)))
              .collect(toImmutableList());
      for (var future : futures) {
        future.get();
      }
    } finally {
      executor.shutdown();
    }
    assertThat(index.size()).isEqualTo(10000);
  }

  // Regression test for a bug where if the RenderOnlyMsgIndex table was allocated with an empty
  // list of ids we would create an internal array of size 1 which would cause us to compute bad
  // `masks` leading to ArrayIndexOutOfBoundExceptions.
  @Test
  public void testAIOOBE() {
    long id = 2369742814572661392L;
    assertThat(
            new RenderOnlyMsgIndex(ImmutableList.of())
                .buildAccessor(ImmutableList.of())
                .getBasicTranslation(id, GrammaticalGender.UNSPECIFIED))
        .isNull();
  }

  @Test
  public void getBasicTranslation_genderMessage_returnsMatchingOrOtherCase() {
    var genderParts =
        new SoyMsgViewerGrammaticalGenderPartForRendering(
            ImmutableList.of(
                SoyMsgRawParts.RawCase.create(
                    GrammaticalGender.MASCULINE, SoyMsgRawParts.of("Male")),
                SoyMsgRawParts.RawCase.create(
                    GrammaticalGender.FEMININE, SoyMsgRawParts.of("Female")),
                SoyMsgRawParts.RawCase.create(
                    GrammaticalGender.OTHER, SoyMsgRawParts.of("Other"))));
    var accessor =
        new RenderOnlyMsgIndex()
            .buildAccessor(ImmutableList.of(RenderOnlySoyMsg.create(1L, genderParts)));

    assertThat(accessor.getBasicTranslation(1L, GrammaticalGender.MASCULINE)).isEqualTo("Male");
    assertThat(accessor.getBasicTranslation(1L, GrammaticalGender.FEMININE)).isEqualTo("Female");
    assertThat(accessor.getBasicTranslation(1L, GrammaticalGender.OTHER)).isEqualTo("Other");
    assertThat(accessor.getBasicTranslation(1L, GrammaticalGender.UNSPECIFIED)).isEqualTo("Other");
    assertThat(accessor.getBasicTranslation(1L, GrammaticalGender.NEUTER)).isEqualTo("Other");
  }

  @Test
  public void getBasicTranslation_genderMessageWithoutOther_fallsBackToFirstCase() {
    var genderParts =
        new SoyMsgViewerGrammaticalGenderPartForRendering(
            ImmutableList.of(
                SoyMsgRawParts.RawCase.create(
                    GrammaticalGender.FEMININE, SoyMsgRawParts.of("Female only")),
                SoyMsgRawParts.RawCase.create(
                    GrammaticalGender.MASCULINE, SoyMsgRawParts.of("Male only"))));
    var accessor =
        new RenderOnlyMsgIndex()
            .buildAccessor(ImmutableList.of(RenderOnlySoyMsg.create(1L, genderParts)));

    assertThat(accessor.getBasicTranslation(1L, GrammaticalGender.MASCULINE))
        .isEqualTo("Male only");
    assertThat(accessor.getBasicTranslation(1L, GrammaticalGender.NEUTER)).isEqualTo("Female only");
  }

  @Test
  public void getBasicTranslation_multiplePartsAndGenderedMultipleParts_returnsFirstTextPart() {
    var multiParts =
        SoyMsgRawParts.builder().add("Hello ").add(PlaceholderName.create("NAME")).build();
    var genderedMultiParts =
        new SoyMsgViewerGrammaticalGenderPartForRendering(
            ImmutableList.of(
                SoyMsgRawParts.RawCase.create(
                    GrammaticalGender.FEMININE,
                    SoyMsgRawParts.builder()
                        .add("Bienvenida ")
                        .add(PlaceholderName.create("NAME"))
                        .build()),
                SoyMsgRawParts.RawCase.create(
                    GrammaticalGender.OTHER, SoyMsgRawParts.of("Welcome"))));
    var accessor =
        new RenderOnlyMsgIndex()
            .buildAccessor(
                ImmutableList.of(
                    RenderOnlySoyMsg.create(1L, multiParts),
                    RenderOnlySoyMsg.create(2L, genderedMultiParts)));

    assertThat(accessor.getBasicTranslation(1L, GrammaticalGender.UNSPECIFIED)).isEqualTo("Hello ");
    assertThat(accessor.getBasicTranslation(2L, GrammaticalGender.FEMININE))
        .isEqualTo("Bienvenida ");
    assertThat(accessor.getBasicTranslation(999L, GrammaticalGender.UNSPECIFIED)).isNull();
  }

  @Test
  public void getBasicTranslation_nonBasicMessages_throwsClassCastException() {
    var pluralPart =
        new SoyMsgPluralPartForRendering(
            PlaceholderName.create("count"),
            0,
            ImmutableList.of(
                SoyMsgRawParts.RawCase.create(
                    SoyMsgPluralCaseSpec.forType(SoyMsgPluralCaseSpec.Type.OTHER),
                    SoyMsgRawParts.of("items"))));
    var selectPart =
        new SoyMsgSelectPartForRendering(
            PlaceholderName.create("kind"),
            ImmutableList.of(SoyMsgRawParts.RawCase.create(null, SoyMsgRawParts.of("other"))));
    var genderedPlural =
        new SoyMsgViewerGrammaticalGenderPartForRendering(
            ImmutableList.of(SoyMsgRawParts.RawCase.create(GrammaticalGender.OTHER, pluralPart)));
    var placeholderOnly = SoyMsgRawParts.builder().add(PlaceholderName.create("NAME")).build();

    var accessor =
        new RenderOnlyMsgIndex()
            .buildAccessor(
                ImmutableList.of(
                    RenderOnlySoyMsg.create(1L, pluralPart),
                    RenderOnlySoyMsg.create(2L, selectPart),
                    RenderOnlySoyMsg.create(3L, genderedPlural),
                    RenderOnlySoyMsg.create(4L, placeholderOnly)));

    assertThrows(
        ClassCastException.class,
        () -> accessor.getBasicTranslation(1L, GrammaticalGender.UNSPECIFIED));
    assertThrows(
        ClassCastException.class,
        () -> accessor.getBasicTranslation(2L, GrammaticalGender.UNSPECIFIED));
    assertThrows(
        ClassCastException.class,
        () -> accessor.getBasicTranslation(3L, GrammaticalGender.UNSPECIFIED));
    assertThrows(
        ClassCastException.class,
        () -> accessor.getBasicTranslation(4L, GrammaticalGender.UNSPECIFIED));
  }

  @Test
  public void testTableSize() {
    assertThrows(IllegalArgumentException.class, () -> RenderOnlyMsgIndex.tableSize(0));
    assertThat(RenderOnlyMsgIndex.tableSize(1)).isEqualTo(4);
    assertThat(RenderOnlyMsgIndex.tableSize(2)).isEqualTo(8);
    assertThat(RenderOnlyMsgIndex.tableSize(3)).isEqualTo(16);
    assertThat(RenderOnlyMsgIndex.tableSize(4)).isEqualTo(16);
    assertThat(RenderOnlyMsgIndex.tableSize(5)).isEqualTo(32);
  }
}
