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

package com.google.template.soy.jbcsrc;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.google.template.soy.base.SourceFilePath;
import com.google.template.soy.base.SourceLogicalPath;
import com.google.template.soy.base.internal.SanitizedContentKind;
import com.google.template.soy.base.internal.SoyFileKind;
import com.google.template.soy.base.internal.TemplateContentKind;
import com.google.template.soy.base.internal.TemplateContentKind.ElementContentKind;
import com.google.template.soy.data.restricted.StringData;
import com.google.template.soy.error.ErrorReporter;
import com.google.template.soy.soytree.CompilationUnit;
import com.google.template.soy.soytree.CompilationUnitAndKind;
import com.google.template.soy.soytree.ExternP;
import com.google.template.soy.soytree.FileMetadata.Extern;
import com.google.template.soy.soytree.FileSetMetadata;
import com.google.template.soy.soytree.FunctionTypeP;
import com.google.template.soy.soytree.Metadata;
import com.google.template.soy.soytree.ParameterP;
import com.google.template.soy.soytree.SoyFileP;
import com.google.template.soy.soytree.SoyTypeP;
import com.google.template.soy.soytree.TemplateMetadataSerializer;
import com.google.template.soy.testing.ExampleExtendable;
import com.google.template.soy.testing.SomeEmbeddedMessage;
import com.google.template.soy.testing.SomeEnum;
import com.google.template.soy.types.AnyType;
import com.google.template.soy.types.BoolType;
import com.google.template.soy.types.DelegatingSoyTypeRegistry;
import com.google.template.soy.types.ExcludeType;
import com.google.template.soy.types.ExtractType;
import com.google.template.soy.types.FloatType;
import com.google.template.soy.types.FunctionType;
import com.google.template.soy.types.FunctionType.Parameter;
import com.google.template.soy.types.GbigintType;
import com.google.template.soy.types.IndexedType;
import com.google.template.soy.types.IntType;
import com.google.template.soy.types.IntersectionType;
import com.google.template.soy.types.IterableType;
import com.google.template.soy.types.LegacyObjectMapType;
import com.google.template.soy.types.ListType;
import com.google.template.soy.types.LiteralType;
import com.google.template.soy.types.MapType;
import com.google.template.soy.types.MessageType;
import com.google.template.soy.types.MutableListType;
import com.google.template.soy.types.MutableMapType;
import com.google.template.soy.types.NamedType;
import com.google.template.soy.types.NeverType;
import com.google.template.soy.types.NonNullableType;
import com.google.template.soy.types.NonUndefinedType;
import com.google.template.soy.types.NullType;
import com.google.template.soy.types.NumberType;
import com.google.template.soy.types.OmitType;
import com.google.template.soy.types.PickType;
import com.google.template.soy.types.RecordType;
import com.google.template.soy.types.RegexpType;
import com.google.template.soy.types.SanitizedType.AttributesType;
import com.google.template.soy.types.SanitizedType.ElementType;
import com.google.template.soy.types.SanitizedType.HtmlType;
import com.google.template.soy.types.SanitizedType.JsType;
import com.google.template.soy.types.SanitizedType.StyleType;
import com.google.template.soy.types.SanitizedType.TrustedResourceUriType;
import com.google.template.soy.types.SanitizedType.UriType;
import com.google.template.soy.types.SetType;
import com.google.template.soy.types.SoyProtoEnumType;
import com.google.template.soy.types.SoyType;
import com.google.template.soy.types.SoyTypeRegistry;
import com.google.template.soy.types.SoyTypeRegistryBuilder;
import com.google.template.soy.types.StringType;
import com.google.template.soy.types.TemplateType;
import com.google.template.soy.types.TemplateType.ParameterKind;
import com.google.template.soy.types.TemplateType.TemplateKind;
import com.google.template.soy.types.UndefinedType;
import com.google.template.soy.types.UnionType;
import com.google.template.soy.types.UnknownType;
import com.google.template.soy.types.VeDataType;
import com.google.template.soy.types.VeType;
import java.util.HashSet;
import java.util.Set;
import javax.annotation.Nullable;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Unit tests for {@link ExternMethodNames}. */
@RunWith(JUnit4.class)
public final class ExternMethodNamesTest {

  private static final SoyTypeRegistry PROTO_REGISTRY =
      new SoyTypeRegistryBuilder()
          .addDescriptors(
              SoyFileKind.DEP,
              ImmutableList.of(
                  SomeEmbeddedMessage.getDescriptor(),
                  ExampleExtendable.getDescriptor(),
                  SomeEnum.getDescriptor()))
          .build();

  private static final SoyType EMBEDDED_PROTO =
      PROTO_REGISTRY
          .getProtoRegistry()
          .getProtoType(SomeEmbeddedMessage.getDescriptor().getFullName());
  private static final SoyType EXTENDABLE_PROTO =
      PROTO_REGISTRY
          .getProtoRegistry()
          .getProtoType(ExampleExtendable.getDescriptor().getFullName());
  private static final SoyType SOME_ENUM =
      PROTO_REGISTRY.getProtoRegistry().getProtoType(SomeEnum.getDescriptor().getFullName());

  @Test
  public void forExtern_hasExpectedFormatAndIsDeterministic() {
    FunctionType fn =
        FunctionType.of(
            ImmutableList.of(Parameter.of("x", StringType.getInstance())), BoolType.getInstance());

    String first = ExternMethodNames.forExtern("myExtern", fn);
    String second = ExternMethodNames.forExtern("myExtern", fn);

    assertThat(first).matches("^myExtern\\$[0-9a-f]{16}$");
    assertThat(first).isEqualTo(second);
  }

  @Test
  public void forExtern_usesAstSignatureWhenSignatureProtoIsNull() {
    FunctionType fn =
        FunctionType.of(
            ImmutableList.of(Parameter.of("x", StringType.getInstance())), BoolType.getInstance());
    Extern astExtern = astExtern("myExtern", fn);

    assertThat(ExternMethodNames.forExtern(astExtern))
        .isEqualTo(ExternMethodNames.forExtern("myExtern", fn));
  }

  @Test
  public void buildMemberMethod_usesDisambiguatedExternName() {
    FunctionType fn =
        FunctionType.of(
            ImmutableList.of(Parameter.of("x", StringType.getInstance())), BoolType.getInstance());
    Extern astExtern = astExtern("myExtern", fn);

    assertThat(ExternCompiler.buildMemberMethod(astExtern, false).getName())
        .isEqualTo(ExternMethodNames.forExtern("myExtern", fn));

    // Header-backed DEPS externs must hash their raw FunctionTypeP even when fromProto collapses
    // a union containing a missing transitive NamedType.
    NamedType missingTransitive =
        NamedType.create("Transitive", "ns.transitive", StringType.getInstance());
    FunctionType srcFn = fn(UnionType.of(missingTransitive, UndefinedType.getInstance()));
    Extern depsExtern = depsExternWithoutTransitiveHeaders("myExtern", srcFn);

    assertThat(depsExtern.getSignature()).isNotEqualTo(srcFn);
    assertThat(ExternCompiler.buildMemberMethod(depsExtern, false).getName())
        .isEqualTo(ExternMethodNames.forExtern("myExtern", srcFn));
  }

  @Test
  public void forExtern_distinguishesCollidingSameArityTypes() {
    // Undefinable distinct protos (both erase to SoyValue when nullish is boxed).
    FunctionType protoA = fn(UnionType.of(EMBEDDED_PROTO, UndefinedType.getInstance()));
    FunctionType protoB = fn(UnionType.of(EXTENDABLE_PROTO, UndefinedType.getInstance()));
    assertThat(ExternMethodNames.forExtern("isPendingReview", protoA))
        .isNotEqualTo(ExternMethodNames.forExtern("isPendingReview", protoB));

    // Distinct record types (both erase to SoyValue).
    FunctionType recA =
        fn(RecordType.of(ImmutableList.of(RecordType.memberOf("a", false, IntType.getInstance()))));
    FunctionType recB =
        fn(
            RecordType.of(
                ImmutableList.of(RecordType.memberOf("b", false, StringType.getInstance()))));
    FunctionType recAOptional =
        fn(RecordType.of(ImmutableList.of(RecordType.memberOf("a", true, IntType.getInstance()))));
    FunctionType recAString =
        fn(
            RecordType.of(
                ImmutableList.of(RecordType.memberOf("a", false, StringType.getInstance()))));
    assertThat(ExternMethodNames.forExtern("f", recA))
        .isNotEqualTo(ExternMethodNames.forExtern("f", recB));
    assertThat(ExternMethodNames.forExtern("f", recA))
        .isNotEqualTo(ExternMethodNames.forExtern("f", recAOptional));
    assertThat(ExternMethodNames.forExtern("f", recA))
        .isNotEqualTo(ExternMethodNames.forExtern("f", recAString));

    // Distinct generic collections (list, iterable, set, map, legacy_object_map).
    assertThat(ExternMethodNames.forExtern("f", fn(ListType.of(IntType.getInstance()))))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(ListType.of(StringType.getInstance()))));
    assertThat(ExternMethodNames.forExtern("f", fn(IterableType.of(IntType.getInstance()))))
        .isNotEqualTo(
            ExternMethodNames.forExtern("f", fn(IterableType.of(StringType.getInstance()))));
    assertThat(ExternMethodNames.forExtern("f", fn(SetType.of(IntType.getInstance()))))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(SetType.of(StringType.getInstance()))));
    assertThat(ExternMethodNames.forExtern("f", fn(ListType.of(IntType.getInstance()))))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(SetType.of(IntType.getInstance()))));
    assertThat(
            ExternMethodNames.forExtern(
                "f", fn(MapType.of(StringType.getInstance(), IntType.getInstance()))))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(SetType.of(IntType.getInstance()))));
    assertThat(
            ExternMethodNames.forExtern(
                "f", fn(LegacyObjectMapType.of(StringType.getInstance(), IntType.getInstance()))))
        .isNotEqualTo(
            ExternMethodNames.forExtern(
                "f",
                fn(LegacyObjectMapType.of(StringType.getInstance(), FloatType.getInstance()))));

    // NamedTypes with identical short names in different namespaces.
    NamedType ns1Foo = NamedType.create("Foo", "ns.one", StringType.getInstance());
    NamedType ns2Foo = NamedType.create("Foo", "ns.two", StringType.getInstance());
    assertThat(ExternMethodNames.forExtern("f", fn(ns1Foo)))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(ns2Foo)));

    // Nested function params with distinct return types, parameter types, and varargs.
    FunctionType fnReturningInt = FunctionType.of(ImmutableList.of(), IntType.getInstance());
    FunctionType fnReturningString = FunctionType.of(ImmutableList.of(), StringType.getInstance());
    assertThat(ExternMethodNames.forExtern("f", fn(fnReturningInt)))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(fnReturningString)));
    assertThat(ExternMethodNames.forExtern("f", fn(fn(IntType.getInstance()))))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(fn(StringType.getInstance()))));

    // Varargs vs non-varargs with identical list parameter type (top-level and nested).
    FunctionType varArgs =
        FunctionType.of(
            ImmutableList.of(Parameter.of("xs", ListType.of(IntType.getInstance()), true)),
            IntType.getInstance());
    FunctionType nonVarArgs =
        FunctionType.of(
            ImmutableList.of(Parameter.of("xs", ListType.of(IntType.getInstance()), false)),
            IntType.getInstance());
    assertThat(ExternMethodNames.forExtern("f", varArgs))
        .isNotEqualTo(ExternMethodNames.forExtern("f", nonVarArgs));
    assertThat(ExternMethodNames.forExtern("f", fn(varArgs)))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(nonVarArgs)));

    // Distinct string literals, elements, VE data types, and proto enums.
    assertThat(ExternMethodNames.forExtern("f", fn(LiteralType.create(StringData.forValue("a")))))
        .isNotEqualTo(
            ExternMethodNames.forExtern("f", fn(LiteralType.create(StringData.forValue("b")))));
    assertThat(ExternMethodNames.forExtern("f", fn(ElementType.getInstance("div"))))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(ElementType.getInstance("span"))));
    assertThat(ExternMethodNames.forExtern("f", fn(VeType.NO_DATA)))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(VeType.of("example.Example"))));
    assertThat(ExternMethodNames.forExtern("f", fn(SOME_ENUM)))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(SoyProtoEnumType.ANY_ENUM)));
    assertThat(ExternMethodNames.forExtern("f", fn(SoyProtoEnumType.ANY_ENUM)))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(SoyProtoEnumType.UNKNOWN_ENUM)));

    // Arity and parameter order.
    assertThat(ExternMethodNames.forExtern("f", fn()))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(IntType.getInstance())));
    assertThat(ExternMethodNames.forExtern("f", fn(IntType.getInstance())))
        .isNotEqualTo(
            ExternMethodNames.forExtern("f", fn(IntType.getInstance(), IntType.getInstance())));
    assertThat(
            ExternMethodNames.forExtern("f", fn(IntType.getInstance(), StringType.getInstance())))
        .isNotEqualTo(
            ExternMethodNames.forExtern("f", fn(StringType.getInstance(), IntType.getInstance())));

    // MapType key and value differences.
    assertThat(
            ExternMethodNames.forExtern(
                "f", fn(MapType.of(StringType.getInstance(), IntType.getInstance()))))
        .isNotEqualTo(
            ExternMethodNames.forExtern(
                "f", fn(MapType.of(IntType.getInstance(), IntType.getInstance()))));
    assertThat(
            ExternMethodNames.forExtern(
                "f", fn(MapType.of(StringType.getInstance(), IntType.getInstance()))))
        .isNotEqualTo(
            ExternMethodNames.forExtern(
                "f", fn(MapType.of(StringType.getInstance(), StringType.getInstance()))));

    // ComputedType argument differences.
    RecordType recAB =
        RecordType.of(
            ImmutableList.of(
                RecordType.memberOf("a", false, IntType.getInstance()),
                RecordType.memberOf("b", false, StringType.getInstance())));
    SoyType keyA = LiteralType.create(StringData.forValue("a"));
    SoyType keyB = LiteralType.create(StringData.forValue("b"));
    assertThat(ExternMethodNames.forExtern("f", fn(PickType.create(recAB, keyA))))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(PickType.create(recAB, keyB))));

    // TemplateType requiredness and content kind differences.
    TemplateType requiredParamTmpl =
        TemplateType.declaredTypeOf(
            ImmutableList.of(
                TemplateType.Parameter.builder()
                    .setName("a")
                    .setKind(ParameterKind.PARAM)
                    .setType(IntType.getInstance())
                    .setRequired(true)
                    .setImplicit(false)
                    .build()),
            HtmlType.getInstance(),
            UndefinedType.getInstance(),
            false,
            false,
            "");
    TemplateType optionalParamTmpl =
        TemplateType.declaredTypeOf(
            ImmutableList.of(
                TemplateType.Parameter.builder()
                    .setName("a")
                    .setKind(ParameterKind.PARAM)
                    .setType(IntType.getInstance())
                    .setRequired(false)
                    .setImplicit(false)
                    .build()),
            HtmlType.getInstance(),
            UndefinedType.getInstance(),
            false,
            false,
            "");
    TemplateType textTmpl =
        TemplateType.declaredTypeOf(
            requiredParamTmpl.getParameters(),
            StringType.getInstance(),
            UndefinedType.getInstance(),
            false,
            false,
            "");
    TemplateType attrParamTmpl =
        TemplateType.declaredTypeOf(
            ImmutableList.of(
                TemplateType.Parameter.builder()
                    .setName("a")
                    .setKind(ParameterKind.ATTRIBUTE)
                    .setType(IntType.getInstance())
                    .setRequired(true)
                    .setImplicit(false)
                    .build()),
            HtmlType.getInstance(),
            UndefinedType.getInstance(),
            false,
            false,
            "");
    TemplateType stringParamTmpl =
        TemplateType.declaredTypeOf(
            ImmutableList.of(
                TemplateType.Parameter.builder()
                    .setName("a")
                    .setKind(ParameterKind.PARAM)
                    .setType(StringType.getInstance())
                    .setRequired(true)
                    .setImplicit(false)
                    .build()),
            HtmlType.getInstance(),
            UndefinedType.getInstance(),
            false,
            false,
            "");
    assertThat(ExternMethodNames.forExtern("f", fn(requiredParamTmpl)))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(optionalParamTmpl)));
    assertThat(ExternMethodNames.forExtern("f", fn(requiredParamTmpl)))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(textTmpl)));
    assertThat(ExternMethodNames.forExtern("f", fn(requiredParamTmpl)))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(attrParamTmpl)));
    assertThat(ExternMethodNames.forExtern("f", fn(requiredParamTmpl)))
        .isNotEqualTo(ExternMethodNames.forExtern("f", fn(stringParamTmpl)));

    // ParameterP.KindP.DEFAULT normalizes to PARAM in raw FunctionTypeP headers.
    FunctionTypeP defaultKindTemplateSig =
        FunctionTypeP.newBuilder()
            .addParameters(
                FunctionTypeP.Parameter.newBuilder()
                    .setName("p0")
                    .setType(
                        SoyTypeP.newBuilder()
                            .setTemplate(
                                SoyTypeP.TemplateTypeP.newBuilder()
                                    .addParameter(
                                        ParameterP.newBuilder()
                                            .setName("a")
                                            .setKind(ParameterP.KindP.DEFAULT)
                                            .setType(IntType.getInstance().toProto())
                                            .setRequired(true))
                                    .setReturnType(HtmlType.getInstance().toProto())
                                    .setUseVariantType(UndefinedType.getInstance().toProto()))))
            .setReturnType(BoolType.getInstance().toProto())
            .build();
    assertThat(
            ExternMethodNames.forExtern(depsExternFromSignatureProto("f", defaultKindTemplateSig)))
        .isEqualTo(ExternMethodNames.forExtern("f", fn(requiredParamTmpl)));

    // Length-prefixed encoding prevents delimiter injection across namespace/name boundaries.
    assertThat(
            ExternMethodNames.forExtern(
                "f", fn(NamedType.create("b", "c,a", StringType.getInstance()))))
        .isNotEqualTo(
            ExternMethodNames.forExtern(
                "f", fn(NamedType.create("a,b", "c", StringType.getInstance()))));
  }

  @Test
  public void forExtern_isInvariantToNonAbiChanges() {
    // Parameter renaming does not change the hash (including nested function parameters).
    FunctionType namedA =
        FunctionType.of(
            ImmutableList.of(Parameter.of("alpha", StringType.getInstance())),
            BoolType.getInstance());
    FunctionType namedB =
        FunctionType.of(
            ImmutableList.of(Parameter.of("beta", StringType.getInstance())),
            BoolType.getInstance());
    assertThat(ExternMethodNames.forExtern("f", namedA))
        .isEqualTo(ExternMethodNames.forExtern("f", namedB));
    assertThat(ExternMethodNames.forExtern("f", fn(namedA)))
        .isEqualTo(ExternMethodNames.forExtern("f", fn(namedB)));

    // Top-level return type does not change the hash.
    FunctionType returnsInt =
        FunctionType.of(
            ImmutableList.of(Parameter.of("x", StringType.getInstance())), IntType.getInstance());
    FunctionType returnsBool =
        FunctionType.of(
            ImmutableList.of(Parameter.of("x", StringType.getInstance())), BoolType.getInstance());
    assertThat(ExternMethodNames.forExtern("f", returnsInt))
        .isEqualTo(ExternMethodNames.forExtern("f", returnsBool));

    // Union member order does not change the hash.
    FunctionType union1 =
        fn(UnionType.of(StringType.getInstance(), IntType.getInstance(), NullType.getInstance()));
    FunctionType union2 =
        fn(UnionType.of(NullType.getInstance(), StringType.getInstance(), IntType.getInstance()));
    assertThat(ExternMethodNames.forExtern("f", union1))
        .isEqualTo(ExternMethodNames.forExtern("f", union2));

    // Record member order does not change the hash.
    RecordType rec1 =
        RecordType.of(
            ImmutableList.of(
                RecordType.memberOf("a", false, IntType.getInstance()),
                RecordType.memberOf("b", true, StringType.getInstance())));
    RecordType rec2 =
        RecordType.of(
            ImmutableList.of(
                RecordType.memberOf("b", true, StringType.getInstance()),
                RecordType.memberOf("a", false, IntType.getInstance())));
    assertThat(ExternMethodNames.forExtern("f", fn(rec1)))
        .isEqualTo(ExternMethodNames.forExtern("f", fn(rec2)));

    // Template parameter order does not change the hash.
    TemplateType tmpl1 =
        TemplateType.declaredTypeOf(
            ImmutableList.of(
                TemplateType.Parameter.builder()
                    .setName("a")
                    .setKind(ParameterKind.PARAM)
                    .setType(IntType.getInstance())
                    .setRequired(true)
                    .setImplicit(false)
                    .build(),
                TemplateType.Parameter.builder()
                    .setName("b")
                    .setKind(ParameterKind.PARAM)
                    .setType(StringType.getInstance())
                    .setRequired(false)
                    .setImplicit(false)
                    .build()),
            HtmlType.getInstance(),
            UndefinedType.getInstance(),
            false,
            false,
            "");
    TemplateType tmpl2 =
        TemplateType.declaredTypeOf(
            ImmutableList.of(
                TemplateType.Parameter.builder()
                    .setName("b")
                    .setKind(ParameterKind.PARAM)
                    .setType(StringType.getInstance())
                    .setRequired(false)
                    .setImplicit(false)
                    .build(),
                TemplateType.Parameter.builder()
                    .setName("a")
                    .setKind(ParameterKind.PARAM)
                    .setType(IntType.getInstance())
                    .setRequired(true)
                    .setImplicit(false)
                    .build()),
            HtmlType.getInstance(),
            UndefinedType.getInstance(),
            false,
            false,
            "");
    assertThat(ExternMethodNames.forExtern("f", fn(tmpl1)))
        .isEqualTo(ExternMethodNames.forExtern("f", fn(tmpl2)));

    // Intersection member order does not change the hash.
    RecordType left =
        RecordType.of(ImmutableList.of(RecordType.memberOf("a", false, IntType.getInstance())));
    RecordType right =
        RecordType.of(ImmutableList.of(RecordType.memberOf("b", false, StringType.getInstance())));
    assertThat(
            ExternMethodNames.forExtern(
                "f", fn(IntersectionType.of(ImmutableList.of(left, right)))))
        .isEqualTo(
            ExternMethodNames.forExtern(
                "f", fn(IntersectionType.of(ImmutableList.of(right, left)))));

    // Mutable list/map types serialize identically to immutable list/map types.
    assertThat(ExternMethodNames.forExtern("f", fn(MutableListType.of(IntType.getInstance()))))
        .isEqualTo(ExternMethodNames.forExtern("f", fn(ListType.of(IntType.getInstance()))));
    assertThat(
            ExternMethodNames.forExtern(
                "f", fn(MutableMapType.of(StringType.getInstance(), IntType.getInstance()))))
        .isEqualTo(
            ExternMethodNames.forExtern(
                "f", fn(MapType.of(StringType.getInstance(), IntType.getInstance()))));
  }

  @Test
  public void forExtern_matchesAfterSrcToDepsProtoRoundTrip() {
    RecordType baseRec =
        RecordType.of(
            ImmutableList.of(
                RecordType.memberOf("a", false, IntType.getInstance()),
                RecordType.memberOf("b", true, StringType.getInstance())));
    NamedType resolvedNamed = NamedType.create("ResolvedRec", "ns.dep", baseRec);
    // Simulates a transitive {type} whose TypeDefP is absent from depHeaders, so DEPS resolves its
    // effective type to UnknownType while SRC knows the full definition.
    NamedType missingTransitiveNamed =
        NamedType.create("TransitiveAlias", "ns.transitive", baseRec);
    NamedType nestedNamed = NamedType.create("OuterAlias", "ns.dep", missingTransitiveNamed);

    SoyType keyA = LiteralType.create(StringData.forValue("a"));
    SoyType keyB = LiteralType.create(StringData.forValue("b"));
    RecordType recWithOptionalMissingNamed =
        RecordType.of(
            ImmutableList.of(
                RecordType.memberOf("req", false, IntType.getInstance()),
                RecordType.memberOf("opt", true, missingTransitiveNamed)));
    TemplateType astTemplateType =
        TemplateType.builder()
            .setTemplateKind(TemplateKind.ELEMENT)
            .setContentKind(ElementContentKind.valueOf("div"))
            .setStrictHtml(true)
            .setAllowExtraAttributes(true)
            .setReservedAttributes(ImmutableSet.of("class"))
            .setParameters(
                ImmutableList.of(
                    TemplateType.Parameter.builder()
                        .setName("p")
                        .setKind(ParameterKind.PARAM)
                        .setType(StringType.getInstance())
                        .setRequired(true)
                        .setImplicit(false)
                        .setDescription("only present in SRC AST")
                        .build(),
                    TemplateType.Parameter.builder()
                        .setName("ariaLabel")
                        .setKind(ParameterKind.ATTRIBUTE)
                        .setType(StringType.getInstance())
                        .setRequired(false)
                        .setImplicit(true)
                        .build()))
            .setDataAllCallSituations(ImmutableList.of())
            .setIdentifierForDebugging("ns.src.myElement")
            .setUseVariantType(StringType.getInstance())
            .setModifiable(true)
            .setModifying(false)
            .setLegacyDeltemplateNamespace("legacy.del")
            .build();
    TemplateType basicTextTemplate =
        TemplateType.builder()
            .setTemplateKind(TemplateKind.BASIC)
            .setContentKind(TemplateContentKind.fromSanitizedContentKind(SanitizedContentKind.TEXT))
            .setStrictHtml(false)
            .setAllowExtraAttributes(false)
            .setReservedAttributes(ImmutableSet.of())
            .setParameters(ImmutableList.of())
            .setDataAllCallSituations(ImmutableList.of())
            .setIdentifierForDebugging("ns.src.myText")
            .setUseVariantType(UndefinedType.getInstance())
            .build();
    TemplateType wildcardElementTemplate =
        TemplateType.builder()
            .setTemplateKind(TemplateKind.ELEMENT)
            .setContentKind(ElementContentKind.WILDCARD)
            .setStrictHtml(true)
            .setAllowExtraAttributes(false)
            .setReservedAttributes(ImmutableSet.of())
            .setParameters(ImmutableList.of())
            .setDataAllCallSituations(ImmutableList.of())
            .setIdentifierForDebugging("ns.src.myWildcardElement")
            .setUseVariantType(UndefinedType.getInstance())
            .build();

    ImmutableList<SoyType> allParamTypes =
        ImmutableList.of(
            AnyType.getInstance(),
            UnknownType.getInstance(),
            NullType.getInstance(),
            UndefinedType.getInstance(),
            BoolType.getInstance(),
            NumberType.getInstance(),
            IntType.getInstance(),
            FloatType.getInstance(),
            StringType.getInstance(),
            GbigintType.getInstance(),
            RegexpType.getInstance(),
            LiteralType.create(StringData.forValue("lit:with,special(chars)")),
            HtmlType.getInstance(),
            ElementType.getInstance("div"),
            ElementType.getInstance(""),
            AttributesType.getInstance(),
            JsType.getInstance(),
            StyleType.getInstance(),
            UriType.getInstance(),
            TrustedResourceUriType.getInstance(),
            MessageType.getInstance(),
            VeDataType.getInstance(),
            VeType.NO_DATA,
            VeType.of("example.Example"),
            IterableType.of(StringType.getInstance()),
            ListType.of(IntType.getInstance()),
            SetType.of(BoolType.getInstance()),
            MapType.of(StringType.getInstance(), IntType.getInstance()),
            LegacyObjectMapType.of(StringType.getInstance(), FloatType.getInstance()),
            EMBEDDED_PROTO,
            SOME_ENUM,
            baseRec,
            recWithOptionalMissingNamed,
            UnionType.of(EMBEDDED_PROTO, UndefinedType.getInstance()),
            UnionType.of(resolvedNamed, NullType.getInstance()),
            FunctionType.of(
                ImmutableList.of(
                    Parameter.of("x", IntType.getInstance()),
                    Parameter.of("rest", ListType.of(StringType.getInstance()), true)),
                BoolType.getInstance()),
            astTemplateType,
            basicTextTemplate,
            wildcardElementTemplate,
            resolvedNamed,
            missingTransitiveNamed,
            nestedNamed,
            IntersectionType.of(
                ImmutableList.of(
                    RecordType.of(
                        ImmutableList.of(RecordType.memberOf("a", false, IntType.getInstance()))),
                    RecordType.of(
                        ImmutableList.of(
                            RecordType.memberOf("b", false, StringType.getInstance()))))),
            IndexedType.create(resolvedNamed, keyA),
            PickType.create(resolvedNamed, keyA),
            OmitType.create(resolvedNamed, keyB),
            ExcludeType.create(
                UnionType.of(StringType.getInstance(), IntType.getInstance()),
                IntType.getInstance()),
            ExtractType.create(
                UnionType.of(StringType.getInstance(), IntType.getInstance()),
                StringType.getInstance()),
            NonNullableType.create(UnionType.of(StringType.getInstance(), NullType.getInstance())),
            NonUndefinedType.create(
                UnionType.of(StringType.getInstance(), UndefinedType.getInstance())));

    SoyTypeRegistry depsRegistry =
        new DelegatingSoyTypeRegistry(PROTO_REGISTRY) {
          @Override
          public SoyType getOrCreateNamedType(String name, String namespace) {
            if (namespace.equals("ns.dep") && name.equals("ResolvedRec")) {
              return resolvedNamed;
            }
            // Simulate missing transitive TypeDefP -> UnknownType effective type.
            return NamedType.create(name, namespace, UnknownType.getInstance());
          }
        };

    Set<String> distinctNames = new HashSet<>();
    for (SoyType paramType : allParamTypes) {
      FunctionType srcFn = fn(paramType);
      FunctionType depsFn =
          (FunctionType)
              TemplateMetadataSerializer.fromProto(
                  srcFn.toProto(),
                  depsRegistry,
                  SourceFilePath.forTest("test.soy"),
                  ErrorReporter.exploding());

      String srcName = ExternMethodNames.forExtern("externSym", srcFn);
      assertWithMessage("paramType=%s (deserialized)", paramType)
          .that(ExternMethodNames.forExtern("externSym", depsFn))
          .isEqualTo(srcName);
      assertWithMessage("paramType=%s (raw proto)", paramType)
          .that(ExternMethodNames.forExtern(depsExternWithoutTransitiveHeaders("externSym", srcFn)))
          .isEqualTo(srcName);
      distinctNames.add(srcName);
    }
    assertThat(distinctNames).hasSize(allParamTypes.size());

    // Top-level varargs flag must round-trip identically through raw FunctionTypeP headers.
    FunctionType varArgsFn =
        FunctionType.of(
            ImmutableList.of(Parameter.of("xs", ListType.of(IntType.getInstance()), true)),
            BoolType.getInstance());
    FunctionType nonVarArgsFn =
        FunctionType.of(
            ImmutableList.of(Parameter.of("xs", ListType.of(IntType.getInstance()), false)),
            BoolType.getInstance());
    Extern depsVarArgs = depsExternWithoutTransitiveHeaders("externSym", varArgsFn);
    assertThat(ExternMethodNames.forExtern(depsVarArgs))
        .isEqualTo(ExternMethodNames.forExtern("externSym", varArgsFn));
    assertThat(ExternMethodNames.forExtern(depsVarArgs))
        .isNotEqualTo(ExternMethodNames.forExtern("externSym", nonVarArgsFn));

    // Unions whose members stay distinct in SRC (e.g. differing AST-only reservedAttributes or
    // mutability) but collapse to a single member on DEPS deserialization must still hash equally.
    TemplateType elemWithReservedAttrs =
        TemplateType.builder()
            .setTemplateKind(TemplateKind.ELEMENT)
            .setContentKind(ElementContentKind.valueOf("div"))
            .setStrictHtml(true)
            .setAllowExtraAttributes(true)
            .setReservedAttributes(ImmutableSet.of("class"))
            .setParameters(ImmutableList.of())
            .setDataAllCallSituations(ImmutableList.of())
            .setIdentifierForDebugging("ns.src.elem1")
            .setUseVariantType(StringType.getInstance())
            .setModifiable(true)
            .setModifying(false)
            .setLegacyDeltemplateNamespace("legacy.del")
            .build();
    TemplateType elemWithoutReservedAttrs =
        TemplateType.builder()
            .setTemplateKind(TemplateKind.ELEMENT)
            .setContentKind(ElementContentKind.valueOf("div"))
            .setStrictHtml(true)
            .setAllowExtraAttributes(false)
            .setReservedAttributes(ImmutableSet.of())
            .setParameters(ImmutableList.of())
            .setDataAllCallSituations(ImmutableList.of())
            .setIdentifierForDebugging("ns.src.elem2")
            .setUseVariantType(UndefinedType.getInstance())
            .build();
    for (SoyType collapsingUnion :
        ImmutableList.of(
            UnionType.of(elemWithReservedAttrs, elemWithoutReservedAttrs),
            UnionType.of(
                ListType.of(IntType.getInstance()), MutableListType.of(IntType.getInstance())))) {
      FunctionType srcFn = fn(collapsingUnion);
      FunctionType depsFn =
          (FunctionType)
              TemplateMetadataSerializer.fromProto(
                  srcFn.toProto(),
                  depsRegistry,
                  SourceFilePath.forTest("test.soy"),
                  ErrorReporter.exploding());
      assertWithMessage("collapsingUnion=%s", collapsingUnion)
          .that(ExternMethodNames.forExtern("externSym", depsFn))
          .isEqualTo(ExternMethodNames.forExtern("externSym", srcFn));
    }
  }

  @Test
  public void forExtern_matchesDepsHeaderWithMissingTransitiveNamedTypesInUnions() {
    RecordType baseRec =
        RecordType.of(
            ImmutableList.of(
                RecordType.memberOf("a", false, IntType.getInstance()),
                RecordType.memberOf("b", true, StringType.getInstance())));
    NamedType missingTransitiveNamed =
        NamedType.create("TransitiveAlias", "ns.transitive", baseRec);
    NamedType nestedNamed = NamedType.create("OuterAlias", "ns.dep", missingTransitiveNamed);
    SoyType keyA = LiteralType.create(StringData.forValue("a"));

    ImmutableList<SoyType> collapsingUnionTypes =
        ImmutableList.of(
            UnionType.of(missingTransitiveNamed, NullType.getInstance()),
            UnionType.of(missingTransitiveNamed, UndefinedType.getInstance()),
            UnionType.of(nestedNamed, NullType.getInstance()),
            ListType.of(UnionType.of(missingTransitiveNamed, NullType.getInstance())),
            UnionType.of(
                PickType.create(missingTransitiveNamed, keyA), UndefinedType.getInstance()),
            UnionType.of(
                IntersectionType.of(ImmutableList.of(missingTransitiveNamed, baseRec)),
                NullType.getInstance()),
            UnionType.of(IndexedType.create(missingTransitiveNamed, keyA), NullType.getInstance()));

    Set<String> distinctNames = new HashSet<>();
    distinctNames.add(ExternMethodNames.forExtern("externSym", fn(UnknownType.getInstance())));
    distinctNames.add(ExternMethodNames.forExtern("externSym", fn(NullType.getInstance())));
    distinctNames.add(ExternMethodNames.forExtern("externSym", fn(UndefinedType.getInstance())));

    for (SoyType paramType : collapsingUnionTypes) {
      FunctionType srcFn = fn(paramType);
      Extern depsExtern = depsExternWithoutTransitiveHeaders("externSym", srcFn);

      // Confirm fromProto actually collapsed the deserialized signature due to missing headers.
      assertWithMessage("expected deserialized signature to collapse for paramType=%s", paramType)
          .that(depsExtern.getSignature())
          .isNotEqualTo(srcFn);

      String srcName = ExternMethodNames.forExtern("externSym", srcFn);
      assertWithMessage("paramType=%s", paramType)
          .that(ExternMethodNames.forExtern(depsExtern))
          .isEqualTo(srcName);
      distinctNames.add(srcName);
    }
    assertThat(distinctNames).hasSize(collapsingUnionTypes.size() + 3);
  }

  @Test
  public void forExtern_handlesUnserializablePrivateImplicitTypes() {
    RecordType recA =
        RecordType.of(ImmutableList.of(RecordType.memberOf("a", false, StringType.getInstance())));
    SoyType keyA = LiteralType.create(StringData.forValue("a"));
    FunctionType neverParam = fn(NeverType.getInstance());
    FunctionType listOfNeverParam = fn(ListType.of(NeverType.getInstance()));
    FunctionType recordOfNeverParam =
        fn(
            RecordType.of(
                ImmutableList.of(RecordType.memberOf("a", false, NeverType.getInstance()))));
    // IndexedType.getProperty() and TemplateType.getUseVariantType() are serialized by doToProto()
    // even though SoyTypes.allLogicalTypes omits them; ensure they route through the fallback.
    FunctionType indexedNeverProp =
        fn(IndexedType.create(recA, ExcludeType.create(keyA, NeverType.getInstance())));
    FunctionType templateNeverVariant =
        fn(
            TemplateType.declaredTypeOf(
                ImmutableList.of(),
                HtmlType.getInstance(),
                NeverType.getInstance(),
                false,
                false,
                ""));

    String neverName = ExternMethodNames.forExtern("priv", neverParam);
    String listOfNeverName = ExternMethodNames.forExtern("priv", listOfNeverParam);
    String recordOfNeverName = ExternMethodNames.forExtern("priv", recordOfNeverParam);
    String indexedNeverPropName = ExternMethodNames.forExtern("priv", indexedNeverProp);
    String templateNeverVariantName = ExternMethodNames.forExtern("priv", templateNeverVariant);

    assertThat(neverName).matches("^priv\\$[0-9a-f]{16}$");
    assertThat(listOfNeverName).matches("^priv\\$[0-9a-f]{16}$");
    assertThat(recordOfNeverName).matches("^priv\\$[0-9a-f]{16}$");
    assertThat(indexedNeverPropName).matches("^priv\\$[0-9a-f]{16}$");
    assertThat(templateNeverVariantName).matches("^priv\\$[0-9a-f]{16}$");
    assertThat(neverName).isNotEqualTo(listOfNeverName);
    assertThat(neverName).isNotEqualTo(recordOfNeverName);
    assertThat(listOfNeverName)
        .isNotEqualTo(
            ExternMethodNames.forExtern("priv", fn(ListType.of(UnknownType.getInstance()))));

    // Overloaded private externs combining an unserializable parameter with NamedTypes that share
    // a short name in different namespaces must still produce distinct hashes.
    NamedType ns1Alias = NamedType.create("Alias", "ns1", recA);
    NamedType ns2Alias =
        NamedType.create(
            "Alias",
            "ns2",
            RecordType.of(
                ImmutableList.of(RecordType.memberOf("b", false, IntType.getInstance()))));
    assertThat(
            ExternMethodNames.forExtern("priv", fn(ns1Alias, ListType.of(NeverType.getInstance()))))
        .isNotEqualTo(
            ExternMethodNames.forExtern(
                "priv", fn(ns2Alias, ListType.of(NeverType.getInstance()))));

    // Varargs vs non-varargs in the unserializable fallback.
    FunctionType varArgsNever =
        FunctionType.of(
            ImmutableList.of(Parameter.of("xs", ListType.of(NeverType.getInstance()), true)),
            BoolType.getInstance());
    assertThat(ExternMethodNames.forExtern("priv", varArgsNever)).isNotEqualTo(listOfNeverName);

    // Top-level return type is excluded from hashing, so a `never` return type does not trigger
    // the unserializable fallback when all parameter types are serializable.
    FunctionType neverReturn =
        FunctionType.of(
            ImmutableList.of(Parameter.of("x", StringType.getInstance())), NeverType.getInstance());
    assertThat(ExternMethodNames.forExtern("priv", neverReturn))
        .isEqualTo(ExternMethodNames.forExtern("priv", fn(StringType.getInstance())));
  }

  private static Extern astExtern(String name, FunctionType signature) {
    return new Extern() {
      @Override
      public SourceLogicalPath getPath() {
        return SourceLogicalPath.create("test.soy");
      }

      @Override
      public String getName() {
        return name;
      }

      @Override
      public FunctionType getSignature() {
        return signature;
      }

      @Override
      @Nullable
      public JavaImpl getJavaImpl() {
        return null;
      }

      @Override
      public boolean hasAutoImpl() {
        return false;
      }

      @Override
      public boolean isJavaAsync() {
        return false;
      }
    };
  }

  private static Extern depsExternWithoutTransitiveHeaders(String name, FunctionType srcFn) {
    return depsExternFromSignatureProto(name, srcFn.toProto().getFunction());
  }

  private static Extern depsExternFromSignatureProto(String name, FunctionTypeP signatureProto) {
    CompilationUnit unit =
        CompilationUnit.newBuilder()
            .addFile(
                SoyFileP.newBuilder()
                    .setFilePath("dep.soy")
                    .setNamespace("ns.dep")
                    .addExterns(ExternP.newBuilder().setName(name).setSignature(signatureProto)))
            .build();
    FileSetMetadata metadata =
        Metadata.metadataForDeps(
            ImmutableList.of(CompilationUnitAndKind.create(SoyFileKind.DEP, unit)),
            ErrorReporter.exploding(),
            PROTO_REGISTRY);
    return Iterables.getOnlyElement(
        metadata.getFile(SourceLogicalPath.create("dep.soy")).getExterns(name));
  }

  private static FunctionType fn(SoyType... paramTypes) {
    ImmutableList.Builder<Parameter> params = ImmutableList.builder();
    for (int i = 0; i < paramTypes.length; i++) {
      params.add(Parameter.of("p" + i, paramTypes[i]));
    }
    return FunctionType.of(params.build(), BoolType.getInstance());
  }
}
