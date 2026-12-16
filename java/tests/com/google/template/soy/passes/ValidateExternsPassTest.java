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
import com.google.template.soy.data.SanitizedContent;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Unit tests for {@link ValidateExternsPass}. */
@RunWith(JUnit4.class)
public final class ValidateExternsPassTest {

  private static final String RUNTIME = TestRuntime.class.getName();
  private static final String SOY_VALUE = SoyValue.class.getName();
  private static final String SANITIZED_CONTENT = SanitizedContent.class.getName();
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
      return CompletableFuture.completedFuture(null);
    }

    public static SanitizedContent sanitizedContentIdentity(SanitizedContent v) {
      return v;
    }

    @FunctionalInterface
    public interface SoyValueParamFn {
      String apply(SoyValue v);
    }

    @FunctionalInterface
    public interface SoyValueReturnFn {
      SoyValue apply(String v);
    }

    public static String invokeSoyValueParamFn(SoyValueParamFn fn) {
      return fn.apply(null);
    }

    public static String invokeSoyValueReturnFn(SoyValueReturnFn fn) {
      return String.valueOf(fn.apply(""));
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
  public void testSoyValueAllowedForNullableAndUndefinableTopLevelTypes() {
    ImmutableList<String> errors =
        parseExternErrors(
            extern(
                "fString",
                "string|null|undefined",
                "string|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fInt",
                "int|null|undefined",
                "int|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fFloat",
                "float|null|undefined",
                "float|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fNumber",
                "number|null|undefined",
                "number|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fBool",
                "bool|null|undefined",
                "bool|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fGbigint",
                "gbigint|null|undefined",
                "gbigint|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fIntFloat",
                "int|float|null|undefined",
                "int|float|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fProto",
                "ExampleExtendable|null|undefined",
                "ExampleExtendable|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fMessage",
                "Message|null|undefined",
                "Message|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fEnum",
                "SomeEnum|null|undefined",
                "SomeEnum|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fIterable",
                "iterable<string>|null|undefined",
                "iterable<string>|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fList",
                "list<string>|null|undefined",
                "list<string>|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fSet",
                "set<string>|null|undefined",
                "set<string>|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fMap",
                "map<string, int>|null|undefined",
                "map<string, int>|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fRecord",
                "[k: string]|null|undefined",
                "[k: string]|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fUri",
                "uri|null|undefined",
                "uri|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fTrustedResourceUri",
                "trusted_resource_uri|null|undefined",
                "trusted_resource_uri|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fAttributes",
                "attributes|null|undefined",
                "attributes|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fHtml",
                "html|null|undefined",
                "html|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fJs",
                "js|null|undefined",
                "js|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fTemplate",
                "(template () => html)|null|undefined",
                "(template () => html)|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fNullOrUndefined",
                "null|undefined",
                "null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            "{type MyStr = string /}",
            "{type MyNullish = string|null|undefined /}",
            extern(
                "fNamedAlias",
                "MyStr|null|undefined",
                "MyNullish",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            noArgExtern(
                "fFutureNullish",
                "string|null|undefined",
                "futureSoyValue",
                "java.util.concurrent.Future<" + SOY_VALUE + ">"));

    assertThat(errors).isEmpty();
  }

  @Test
  public void testTypedJavaStillAllowedForNullishTopLevelTypes() {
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
  public void testSoyValueRejectedUnlessBothNullableAndUndefinable() {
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
                "fNullableIntFloat",
                "int|float|null",
                "int|float|null",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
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
                "java.util.concurrent.Future<" + SOY_VALUE + ">"),
            extern(
                "fUndefinableString",
                "string|undefined",
                "string|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fUndefinableInt",
                "int|undefined",
                "int|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fUndefinableIntFloat",
                "int|float|undefined",
                "int|float|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fUndefinableProto",
                "ExampleExtendable|undefined",
                "ExampleExtendable|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            noArgExtern(
                "fFutureUndefinable",
                "string|undefined",
                "futureSoyValue",
                "java.util.concurrent.Future<" + SOY_VALUE + ">"),
            extern(
                "fSoyValueSubclass",
                "string|null|undefined",
                "string|null|undefined",
                "sanitizedContentIdentity",
                SANITIZED_CONTENT,
                SANITIZED_CONTENT));

    assertThat(errors)
        .containsExactly(
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'string'.",
            "Soy type 'string' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'null|string'.",
            "Soy type 'null|string' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'int|null'.",
            "Soy type 'int|null' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'float|int|null'.",
            "Soy type 'float|int|null' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '"
                + SOY_VALUE
                + "' is not coercible to Soy type 'example.ExampleExtendable|null'.",
            "Soy type 'example.ExampleExtendable|null' is not coercible to Java type '"
                + SOY_VALUE
                + "'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'null|string'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'string|undefined'.",
            "Soy type 'string|undefined' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'int|undefined'.",
            "Soy type 'int|undefined' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'float|int|undefined'.",
            "Soy type 'float|int|undefined' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '"
                + SOY_VALUE
                + "' is not coercible to Soy type 'example.ExampleExtendable|undefined'.",
            "Soy type 'example.ExampleExtendable|undefined' is not coercible to Java type '"
                + SOY_VALUE
                + "'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'string|undefined'.",
            "Java type '"
                + SANITIZED_CONTENT
                + "' is not coercible to Soy type 'null|string|undefined'.",
            "Soy type 'null|string|undefined' is not coercible to Java type '"
                + SANITIZED_CONTENT
                + "'.");
  }

  @Test
  public void testObjectRejectedForSingleNullishTypes() {
    ImmutableList<String> errors =
        parseExternErrors(
            extern(
                "fString",
                "string|null|undefined",
                "string|null|undefined",
                "objectIdentity",
                "java.lang.Object",
                "java.lang.Object"),
            extern(
                "fInt",
                "int|null|undefined",
                "int|null|undefined",
                "objectIdentity",
                "java.lang.Object",
                "java.lang.Object"),
            extern(
                "fIntFloat",
                "int|float|null|undefined",
                "int|float|null|undefined",
                "objectIdentity",
                "java.lang.Object",
                "java.lang.Object"),
            extern(
                "fNullOrUndefined",
                "null|undefined",
                "null|undefined",
                "objectIdentity",
                "java.lang.Object",
                "java.lang.Object"),
            extern(
                "fProto",
                "ExampleExtendable|null|undefined",
                "ExampleExtendable|null|undefined",
                "objectIdentity",
                "java.lang.Object",
                "java.lang.Object"));

    assertThat(errors)
        .containsExactly(
            "Java type 'java.lang.Object' is not coercible to Soy type 'null|string|undefined'.",
            "Soy type 'null|string|undefined' is not coercible to Java type 'java.lang.Object'.",
            "Java type 'java.lang.Object' is not coercible to Soy type 'int|null|undefined'.",
            "Soy type 'int|null|undefined' is not coercible to Java type 'java.lang.Object'.",
            "Java type 'java.lang.Object' is not coercible to Soy type 'float|int|null|undefined'.",
            "Soy type 'float|int|null|undefined' is not coercible to Java type 'java.lang.Object'.",
            "Java type 'java.lang.Object' is not coercible to Soy type 'null|undefined'.",
            "Soy type 'null|undefined' is not coercible to Java type 'java.lang.Object'.",
            "Java type 'java.lang.Object' is not coercible to Soy type"
                + " 'example.ExampleExtendable|null|undefined'.",
            "Soy type 'example.ExampleExtendable|null|undefined' is not coercible to Java type"
                + " 'java.lang.Object'.");
  }

  @Test
  public void testSoyValueRejectedInNestedPositions() {
    ImmutableList<String> errors =
        parseExternErrors(
            extern(
                "fList",
                "list<string|null|undefined>",
                "list<string|null|undefined>",
                "listSoyValue",
                "java.util.List",
                "com.google.common.collect.ImmutableList"),
            extern(
                "fSet",
                "set<string|null|undefined>",
                "set<string|null|undefined>",
                "setSoyValue",
                "java.util.Set",
                "com.google.common.collect.ImmutableSet"),
            extern(
                "fIterable",
                "iterable<string|null|undefined>",
                "iterable<string|null|undefined>",
                "iterableSoyValue",
                "java.lang.Iterable",
                "java.lang.Iterable"),
            extern(
                "fMap",
                "map<string, string|null|undefined>",
                "map<string, string|null|undefined>",
                "mapSoyValue",
                "java.util.Map",
                "com.google.common.collect.ImmutableMap"),
            noArgExtern(
                "fListFuture",
                "list<string|null|undefined>",
                "listFutureSoyValue",
                "com.google.common.collect.ImmutableList"),
            extern(
                "fNullableRecordMember",
                "[k: string|null]",
                "[k: string|null]",
                "mapSoyValue",
                "java.util.Map",
                "com.google.common.collect.ImmutableMap"),
            extern(
                "fFunctionalParam",
                "(x: string|null|undefined) => string",
                "string",
                "invokeSoyValueParamFn",
                TestRuntime.SoyValueParamFn.class.getName(),
                "java.lang.String"),
            extern(
                "fFunctionalReturn",
                "(x: string) => string|null|undefined",
                "string",
                "invokeSoyValueReturnFn",
                TestRuntime.SoyValueReturnFn.class.getName(),
                "java.lang.String"));

    assertThat(errors)
        .containsExactly(
            "Java type 'com.google.common.collect.ImmutableList<"
                + SOY_VALUE
                + ">' is not coercible to Soy type 'list<null|string|undefined>'.",
            "Soy type 'list<null|string|undefined>' is not coercible to Java type 'java.util.List<"
                + SOY_VALUE
                + ">'.",
            "Java type 'com.google.common.collect.ImmutableSet<"
                + SOY_VALUE
                + ">' is not coercible to Soy type 'set<null|string|undefined>'.",
            "Soy type 'set<null|string|undefined>' is not coercible to Java type 'java.util.Set<"
                + SOY_VALUE
                + ">'.",
            "Java type 'java.lang.Iterable<"
                + SOY_VALUE
                + ">' is not coercible to Soy type 'iterable<null|string|undefined>'.",
            "Soy type 'iterable<null|string|undefined>' is not coercible to Java type"
                + " 'java.lang.Iterable<"
                + SOY_VALUE
                + ">'.",
            "Java type 'com.google.common.collect.ImmutableMap<java.lang.String, "
                + SOY_VALUE
                + ">' is not coercible to Soy type 'map<string,null|string|undefined>'.",
            "Soy type 'map<string,null|string|undefined>' is not coercible to Java type"
                + " 'java.util.Map<java.lang.String, "
                + SOY_VALUE
                + ">'.",
            "Java type 'com.google.common.collect.ImmutableList<java.util.concurrent.Future<"
                + SOY_VALUE
                + ">>' is not coercible to Soy type 'list<null|string|undefined>'.",
            "Java type 'com.google.common.collect.ImmutableMap<java.lang.String, "
                + SOY_VALUE
                + ">' is not coercible to Soy type '[k: null|string]'.",
            "Soy type '[k: null|string]' is not coercible to Java type 'java.util.Map<"
                + "java.lang.String, "
                + SOY_VALUE
                + ">'.",
            "Soy type '(x: null|string|undefined) => string' is not coercible to Java type '"
                + TestRuntime.SoyValueParamFn.class.getName()
                + "'.",
            "Soy type '(x: string) => null|string|undefined' is not coercible to Java type '"
                + TestRuntime.SoyValueReturnFn.class.getName()
                + "'.");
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
  public void testSoyValueRejectedForDisallowedExternKinds() {
    ImmutableList<String> errors =
        parseExternErrors(
            extern(
                "fVe",
                "ve<null>|null|undefined",
                "ve<null>|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            noArgExtern(
                "fFutureVe",
                "ve<null>|null|undefined",
                "futureSoyValue",
                "java.util.concurrent.Future<" + SOY_VALUE + ">"),
            extern(
                "fCss",
                "css|null|undefined",
                "css|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fLegacyMap",
                "legacy_object_map<string, string>|null|undefined",
                "legacy_object_map<string, string>|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE),
            extern(
                "fFunction",
                "((x: int) => int)|null|undefined",
                "((x: int) => int)|null|undefined",
                "soyValueIdentity",
                SOY_VALUE,
                SOY_VALUE));

    assertThat(errors)
        .containsExactly(
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'null|undefined|ve<null>'.",
            "Soy type 'null|undefined|ve<null>' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'null|undefined|ve<null>'.",
            "Java type '" + SOY_VALUE + "' is not coercible to Soy type 'css|null|undefined'.",
            "Soy type 'css|null|undefined' is not coercible to Java type '" + SOY_VALUE + "'.",
            "Java type '"
                + SOY_VALUE
                + "' is not coercible to Soy type"
                + " 'legacy_object_map<string,string>|null|undefined'.",
            "Soy type 'legacy_object_map<string,string>|null|undefined' is not coercible to Java"
                + " type '"
                + SOY_VALUE
                + "'.",
            "Java type '"
                + SOY_VALUE
                + "' is not coercible to Soy type '(x: int) => int|null|undefined'.",
            "Soy type '(x: int) => int|null|undefined' is not coercible to Java type '"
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
