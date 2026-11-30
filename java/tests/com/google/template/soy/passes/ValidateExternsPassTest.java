/*
 * Copyright 2026 Google Inc.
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

package com.google.template.soy.passes;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.truth.Truth.assertThat;

import com.google.common.base.Joiner;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.template.soy.base.internal.SoyFileKind;
import com.google.template.soy.data.SoyValue;
import com.google.template.soy.error.ErrorReporter;
import com.google.template.soy.error.SoyError;
import com.google.template.soy.testing.ExampleExtendable;
import com.google.template.soy.testing.SoyFileSetParserBuilder;
import com.google.template.soy.types.SoyTypeRegistry;
import com.google.template.soy.types.SoyTypeRegistryBuilder;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Future;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Unit tests for {@link ValidateExternsPass}. */
@RunWith(JUnit4.class)
public final class ValidateExternsPassTest {

  private static final String RUNTIME = TestRuntime.class.getName();
  private static final String SOY_VALUE = SoyValue.class.getName();
  private static final String PROTO_PATH = ExampleExtendable.getDescriptor().getFile().getName();
  private static final SoyTypeRegistry TYPE_REGISTRY =
      new SoyTypeRegistryBuilder()
          .addDescriptors(
              SoyFileKind.DEP, ImmutableList.of(ExampleExtendable.getDescriptor().getFile()))
          .build();

  /** Java implementations referenced reflectively by test externs. */
  public static final class TestRuntime {
    public static SoyValue soyValueIdentity(SoyValue v) {
      return v;
    }

    public static Future<SoyValue> futureSoyValue() {
      return null;
    }

    public static Object objectIdentity(Object v) {
      return v;
    }

    public static String stringIdentity(String v) {
      return v;
    }

    public static Integer integerIdentity(Integer v) {
      return v;
    }

    public static ExampleExtendable protoIdentity(ExampleExtendable v) {
      return v;
    }

    public static ImmutableList<SoyValue> listSoyValue(List<SoyValue> v) {
      return ImmutableList.of();
    }

    public static ImmutableSet<SoyValue> setSoyValue(Set<SoyValue> v) {
      return ImmutableSet.of();
    }

    public static Iterable<SoyValue> iterableSoyValue(Iterable<SoyValue> v) {
      return v;
    }

    public static ImmutableMap<String, SoyValue> mapSoyValue(Map<String, SoyValue> v) {
      return ImmutableMap.of();
    }

    public static ImmutableList<Future<SoyValue>> listFutureSoyValue() {
      return ImmutableList.of();
    }

    private TestRuntime() {}
  }

  @Test
  public void testSoyValueAllowedForUndefinableTopLevelTypes() {
    ImmutableList<String> errors =
        parseExternErrors(
            extern(
                "fString",
                "string|undefined",
                "string|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fInt", "int|undefined", "int|undefined", "soyValueIdentity", SOY_VALUE, SOY_VALUE),
            extern(
                "fBool",
                "bool|undefined",
                "bool|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fIntFloat",
                "int|float|undefined",
                "int|float|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fProto",
                "ExampleExtendable|undefined",
                "ExampleExtendable|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fEnum",
                "SomeEnum|undefined",
                "SomeEnum|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fList",
                "list<string>|undefined",
                "list<string>|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fMap",
                "map<string, int>|undefined",
                "map<string, int>|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fNullishString",
                "string|null|undefined",
                "string|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fNullishInt",
                "int|null|undefined",
                "int|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fNullishProto",
                "ExampleExtendable|null|undefined",
                "ExampleExtendable|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            noArgExtern(
                "fFutureUndef",
                "string|undefined",
                "futureSoyValue",
                "java.util.concurrent.Future<" + SOY_VALUE + ">"),
            noArgExtern(
                "fFutureNullish",
                "string|null|undefined",
                "futureSoyValue",
                "java.util.concurrent.Future<" + SOY_VALUE + ">"));

    assertThat(errors).isEmpty();
  }

  @Test
  public void testUnboxedTypesStillAllowedForUndefinableTopLevelTypes() {
    ImmutableList<String> errors =
        parseExternErrors(
            extern(
                "fString",
                "string|undefined",
                "string|undefined",
                "stringIdentity",
                "java.lang.String",
                "java.lang.String"),
            extern(
                "fInt",
                "int|null|undefined",
                "int|null|undefined",
                "integerIdentity",
                "java.lang.Integer",
                "java.lang.Integer"),
            extern(
                "fProto",
                "ExampleExtendable|undefined",
                "ExampleExtendable|undefined",
                "protoIdentity",
                ExampleExtendable.class.getName(),
                ExampleExtendable.class.getName()));

    assertThat(errors).isEmpty();
  }

  @Test
  public void testSoyValueRejectedForNonUndefinableTypes() {
    ImmutableList<String> errors =
        parseExternErrors(
            extern("fString", "string", "string", "soyValueIdentity", SOY_VALUE, SOY_VALUE),
            extern(
                "fNullableString",
                "string|null",
                "string|null",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fNullableInt", "int|null", "int|null", "soyValueIdentity", SOY_VALUE, SOY_VALUE),
            extern(
                "fNullableProto",
                "ExampleExtendable|null",
                "ExampleExtendable|null",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            noArgExtern(
                "fFutureNullable",
                "string|null",
                "futureSoyValue",
                "java.util.concurrent.Future<" + SOY_VALUE + ">"));

    assertThat(errors)
        .containsExactly(
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'string'.",
            "Soy type 'string' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'null|string'.",
            "Soy type 'null|string' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'int|null'.",
            "Soy type 'int|null' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '"
                + SOY_VALUE
                + "' is not coercible to Soy type 'example.ExampleExtendable|null'.",
            "Soy type 'example.ExampleExtendable|null' is not coercible to Java type '"
                + SOY_VALUE
                + "'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'null|string'.");
  }

  @Test
  public void testObjectRejectedForSingleUndefinableTypes() {
    ImmutableList<String> errors =
        parseExternErrors(
            extern(
                "fString",
                "string|undefined",
                "string|undefined",
                "objectIdentity",
                "java.lang.Object",
                "java.lang.Object"),
            extern(
                "fInt",
                "int|undefined",
                "int|undefined",
                "objectIdentity",
                "java.lang.Object",
                "java.lang.Object"),
            extern(
                "fProto",
                "ExampleExtendable|undefined",
                "ExampleExtendable|undefined",
                "objectIdentity",
                "java.lang.Object",
                "java.lang.Object"));

    assertThat(errors)
        .containsExactly(
            "Java type 'java.lang.Object' is not coercible to Soy type 'string|undefined'.",
            "Soy type 'string|undefined' is not coercible to Java type 'java.lang.Object'.",
            "Java type 'java.lang.Object' is not coercible to Soy type 'int|undefined'.",
            "Soy type 'int|undefined' is not coercible to Java type 'java.lang.Object'.",
            "Java type 'java.lang.Object' is not coercible to Soy type"
                + " 'example.ExampleExtendable|undefined'.",
            "Soy type 'example.ExampleExtendable|undefined' is not coercible to Java type"
                + " 'java.lang.Object'.");
  }

  @Test
  public void testSoyValueRejectedInsideCollectionElements() {
    ImmutableList<String> errors =
        parseExternErrors(
            extern(
                "fList",
                "list<string|undefined>",
                "list<string|undefined>",
                "listSoyValue",
                "java.util.List",
                "com.google.common.collect.ImmutableList"),
            extern(
                "fSet",
                "set<string|undefined>",
                "set<string|undefined>",
                "setSoyValue",
                "java.util.Set",
                "com.google.common.collect.ImmutableSet"),
            extern(
                "fIterable",
                "iterable<string|undefined>",
                "iterable<string|undefined>",
                "iterableSoyValue",
                "java.lang.Iterable",
                "java.lang.Iterable"),
            extern(
                "fMap",
                "map<string, string|undefined>",
                "map<string, string|undefined>",
                "mapSoyValue",
                "java.util.Map",
                "com.google.common.collect.ImmutableMap"),
            noArgExtern(
                "fListFuture",
                "list<string|undefined>",
                "listFutureSoyValue",
                "com.google.common.collect.ImmutableList"));

    assertThat(errors)
        .containsExactly(
            "Java type 'com.google.common.collect.ImmutableList<"
                + SOY_VALUE
                + ">' is not coercible to Soy type 'list<string|undefined>'.",
            "Soy type 'list<string|undefined>' is not coercible to Java type 'java.util.List<"
                + SOY_VALUE
                + ">'.",
            "Java type 'com.google.common.collect.ImmutableSet<"
                + SOY_VALUE
                + ">' is not coercible to Soy type 'set<string|undefined>'.",
            "Soy type 'set<string|undefined>' is not coercible to Java type 'java.util.Set<"
                + SOY_VALUE
                + ">'.",
            "Java type 'java.lang.Iterable<"
                + SOY_VALUE
                + ">' is not coercible to Soy type 'iterable<string|undefined>'.",
            "Soy type 'iterable<string|undefined>' is not coercible to Java type"
                + " 'java.lang.Iterable<"
                + SOY_VALUE
                + ">'.",
            "Java type 'com.google.common.collect.ImmutableMap<java.lang.String, "
                + SOY_VALUE
                + ">' is not coercible to Soy type 'map<string,string|undefined>'.",
            "Soy type 'map<string,string|undefined>' is not coercible to Java type"
                + " 'java.util.Map<java.lang.String, "
                + SOY_VALUE
                + ">'.",
            "Java type 'com.google.common.collect.ImmutableList<java.util.concurrent.Future<"
                + SOY_VALUE
                + ">>' is not coercible to Soy type 'list<string|undefined>'.");
  }

  @Test
  public void testSoyValueAllowedForRecordMembersWithUndefined() {
    ImmutableList<String> errors =
        parseExternErrors(
            extern(
                "fRecord",
                "[k?: string]",
                "[k?: string]",
                "mapSoyValue",
                "java.util.Map",
                "com.google.common.collect.ImmutableMap"));

    assertThat(errors).isEmpty();
  }

  @Test
  public void testSoyValueRejectedForDisallowedExternKindsWithUndefined() {
    ImmutableList<String> errors =
        parseExternErrors(
            extern(
                "fVe",
                "ve<null>|undefined",
                "ve<null>|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            noArgExtern(
                "fFutureVe",
                "ve<null>|undefined",
                "futureSoyValue",
                "java.util.concurrent.Future<" + SOY_VALUE + ">"),
            extern(
                "fCss", "css|undefined", "css|undefined", "soyValueIdentity", SOY_VALUE, SOY_VALUE),
            extern(
                "fLegacyMap",
                "legacy_object_map<string, string>|undefined",
                "legacy_object_map<string, string>|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fFunction",
                "((x: int) => int)|undefined",
                "((x: int) => int)|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE));

    assertThat(errors)
        .containsExactly(
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'undefined|ve<null>'.",
            "Soy type 'undefined|ve<null>' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'undefined|ve<null>'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'css|undefined'.",
            "Soy type 'css|undefined' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '"
                + SOY_VALUE
                + "' is not coercible to Soy type 'legacy_object_map<string,string>|undefined'.",
            "Soy type 'legacy_object_map<string,string>|undefined' is not coercible to Java type '"
                + SOY_VALUE
                + "'.",
            "Java type '"
                + SOY_VALUE
                + "' is not coercible to Soy type '(x: int) => int|undefined'.",
            "Soy type '(x: int) => int|undefined' is not coercible to Java type '"
                + SOY_VALUE
                + "'.");
  }

  private static ImmutableList<String> parseExternErrors(String... externDecls) {
    ErrorReporter errorReporter = ErrorReporter.create();
    String soyFile =
        Joiner.on('\n')
            .join(
                "{namespace ns}",
                "import {ExampleExtendable, SomeEnum} from '" + PROTO_PATH + "';",
                Joiner.on('\n').join(externDecls));
    SoyFileSetParserBuilder.forFileContents(soyFile)
        .typeRegistry(TYPE_REGISTRY)
        .errorReporter(errorReporter)
        .parse();
    return errorReporter.getErrors().stream().map(SoyError::message).collect(toImmutableList());
  }

  private static String extern(
      String name,
      String soyParam,
      String soyReturn,
      String method,
      String javaParam,
      String javaReturn) {
    return Joiner.on('\n')
        .join(
            "{extern " + name + ": (p: " + soyParam + ") => " + soyReturn + "}",
            "  {javaimpl class=\"" + RUNTIME + "\" method=\"" + method + "\"",
            "      params=\"" + javaParam + "\" return=\"" + javaReturn + "\" /}",
            "{/extern}");
  }

  private static String noArgExtern(
      String name, String soyReturn, String method, String javaReturn) {
    return Joiner.on('\n')
        .join(
            "{extern " + name + ": () => " + soyReturn + "}",
            "  {javaimpl class=\"" + RUNTIME + "\" method=\"" + method + "\"",
            "      params=\"\" return=\"" + javaReturn + "\" /}",
            "{/extern}");
  }
}
