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

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.template.soy.base.SourceLogicalPath;
import com.google.template.soy.base.internal.SoyFileKind;
import com.google.template.soy.base.internal.TemplateContentKind.ElementContentKind;
import com.google.template.soy.data.restricted.StringData;
import com.google.template.soy.error.ErrorReporter;
import com.google.template.soy.soytree.CompilationUnit;
import com.google.template.soy.soytree.CompilationUnitAndKind;
import com.google.template.soy.soytree.ExternP;
import com.google.template.soy.soytree.FileMetadata.Extern;
import com.google.template.soy.soytree.FileSetMetadata;
import com.google.template.soy.soytree.Metadata;
import com.google.template.soy.soytree.SoyFileP;
import com.google.template.soy.testing.ExampleExtendable;
import com.google.template.soy.testing.SomeEmbeddedMessage;
import com.google.template.soy.testing.SomeEnum;
import com.google.template.soy.types.BoolType;
import com.google.template.soy.types.ExcludeType;
import com.google.template.soy.types.ExtractType;
import com.google.template.soy.types.FunctionType;
import com.google.template.soy.types.FunctionType.Parameter;
import com.google.template.soy.types.IndexedType;
import com.google.template.soy.types.IntType;
import com.google.template.soy.types.IntersectionType;
import com.google.template.soy.types.ListType;
import com.google.template.soy.types.LiteralType;
import com.google.template.soy.types.MapType;
import com.google.template.soy.types.NamedType;
import com.google.template.soy.types.NeverType;
import com.google.template.soy.types.NonNullableType;
import com.google.template.soy.types.NonUndefinedType;
import com.google.template.soy.types.NullType;
import com.google.template.soy.types.OmitType;
import com.google.template.soy.types.PickType;
import com.google.template.soy.types.RecordType;
import com.google.template.soy.types.SanitizedType.ElementType;
import com.google.template.soy.types.SanitizedType.HtmlType;
import com.google.template.soy.types.SetType;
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
import com.google.template.soy.types.VeType;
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
    FunctionType noArgs = FunctionType.of(ImmutableList.of(), BoolType.getInstance());
    FunctionType oneArg =
        FunctionType.of(
            ImmutableList.of(Parameter.of("x", StringType.getInstance())), BoolType.getInstance());

    String noArgsName = ExternMethodNames.forExtern("myExtern", noArgs);
    String oneArgName = ExternMethodNames.forExtern("myExtern", oneArg);

    assertThat(noArgsName).matches("^myExtern\\$[0-9a-f]{16}$");
    assertThat(oneArgName).matches("^myExtern\\$[0-9a-f]{16}$");
    assertThat(oneArgName).isEqualTo(ExternMethodNames.forExtern("myExtern", oneArg));
    assertThat(noArgsName).isNotEqualTo(oneArgName);
  }

  @Test
  public void forExtern_matchesAstBackedExtern() {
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
    assertThat(ExternMethodNames.forExtern("fn", recA))
        .isNotEqualTo(ExternMethodNames.forExtern("fn", recB));

    // Container element types, map vs. set, and HTML vs. element tags.
    assertThat(ExternMethodNames.forExtern("fn", fn(ListType.of(IntType.getInstance()))))
        .isNotEqualTo(ExternMethodNames.forExtern("fn", fn(ListType.of(StringType.getInstance()))));
    assertThat(
            ExternMethodNames.forExtern(
                "fn", fn(MapType.of(StringType.getInstance(), IntType.getInstance()))))
        .isNotEqualTo(ExternMethodNames.forExtern("fn", fn(SetType.of(StringType.getInstance()))));
    assertThat(ExternMethodNames.forExtern("fn", fn(HtmlType.getInstance())))
        .isNotEqualTo(ExternMethodNames.forExtern("fn", fn(ElementType.getInstance("div"))));

    // Same-short-name NamedTypes from different namespaces.
    NamedType ns1Foo = NamedType.create("Foo", "ns.one", StringType.getInstance());
    NamedType ns2Foo = NamedType.create("Foo", "ns.two", IntType.getInstance());
    assertThat(ExternMethodNames.forExtern("fn", fn(ns1Foo)))
        .isNotEqualTo(ExternMethodNames.forExtern("fn", fn(ns2Foo)));

    // Nested function parameters differing only by return type.
    FunctionType cbInt = FunctionType.of(ImmutableList.of(), IntType.getInstance());
    FunctionType cbStr = FunctionType.of(ImmutableList.of(), StringType.getInstance());
    assertThat(ExternMethodNames.forExtern("fn", fn(cbInt)))
        .isNotEqualTo(ExternMethodNames.forExtern("fn", fn(cbStr)));

    // Varargs vs. non-varargs with the same list parameter type.
    FunctionType nonVarArgs =
        FunctionType.of(
            ImmutableList.of(Parameter.of("xs", ListType.of(StringType.getInstance()), false)),
            BoolType.getInstance());
    FunctionType varArgs =
        FunctionType.of(
            ImmutableList.of(Parameter.of("xs", ListType.of(StringType.getInstance()), true)),
            BoolType.getInstance());
    assertThat(ExternMethodNames.forExtern("fn", nonVarArgs))
        .isNotEqualTo(ExternMethodNames.forExtern("fn", varArgs));
  }

  @Test
  public void forExtern_invariantToParamNamesReturnTypeAndUnionOrder() {
    FunctionType original =
        FunctionType.of(
            ImmutableList.of(
                Parameter.of(
                    "first", UnionType.of(StringType.getInstance(), IntType.getInstance())),
                Parameter.of("second", BoolType.getInstance())),
            StringType.getInstance());

    FunctionType renamedParams =
        FunctionType.of(
            ImmutableList.of(
                Parameter.of("a", UnionType.of(StringType.getInstance(), IntType.getInstance())),
                Parameter.of("b", BoolType.getInstance())),
            StringType.getInstance());

    FunctionType differentReturn =
        FunctionType.of(
            ImmutableList.of(
                Parameter.of(
                    "first", UnionType.of(StringType.getInstance(), IntType.getInstance())),
                Parameter.of("second", BoolType.getInstance())),
            IntType.getInstance());

    FunctionType reorderedUnion =
        FunctionType.of(
            ImmutableList.of(
                Parameter.of(
                    "first", UnionType.of(IntType.getInstance(), StringType.getInstance())),
                Parameter.of("second", BoolType.getInstance())),
            StringType.getInstance());

    String expected = ExternMethodNames.forExtern("myFn", original);
    assertThat(ExternMethodNames.forExtern("myFn", renamedParams)).isEqualTo(expected);
    assertThat(ExternMethodNames.forExtern("myFn", differentReturn)).isEqualTo(expected);
    assertThat(ExternMethodNames.forExtern("myFn", reorderedUnion)).isEqualTo(expected);
    assertThat(
            ExternMethodNames.forExtern(depsExternWithoutTransitiveHeaders("myFn", renamedParams)))
        .isEqualTo(expected);
    assertThat(
            ExternMethodNames.forExtern(
                depsExternWithoutTransitiveHeaders("myFn", differentReturn)))
        .isEqualTo(expected);
  }

  @Test
  public void forExtern_matchesAcrossSrcAndDepsWithoutIndirectTypeHeaders() {
    // When transitive `.soyh` headers are omitted during DEPS compilation,
    // TemplateMetadataSerializer.fromProto resolves missing NamedTypes to UnknownType and
    // simplifies unions containing them (e.g. `NamedType|undefined` -> `UnknownType`). Hashing the
    // raw FunctionTypeP on DEPS keeps SRC and DEPS hashes identical.
    NamedType missingTransitive =
        NamedType.create("Transitive", "ns.transitive", StringType.getInstance());
    FunctionType unionWithMissingNamed =
        fn(UnionType.of(missingTransitive, UndefinedType.getInstance()));
    Extern depsUnion = depsExternWithoutTransitiveHeaders("myFn", unionWithMissingNamed);
    assertThat(depsUnion.getSignature()).isNotEqualTo(unionWithMissingNamed);
    assertThat(ExternMethodNames.forExtern(depsUnion))
        .isEqualTo(ExternMethodNames.forExtern("myFn", unionWithMissingNamed));

    // Complex composite types (including NamedType, computed types, TemplateType, protos, VEs)
    // all round-trip identically through ExternP.
    RecordType recA =
        RecordType.of(ImmutableList.of(RecordType.memberOf("a", false, StringType.getInstance())));
    RecordType recB =
        RecordType.of(ImmutableList.of(RecordType.memberOf("b", true, IntType.getInstance())));
    NamedType namedRec = NamedType.create("Rec", "ns.dep", recA);
    LiteralType litA = LiteralType.create(StringData.forValue("a"));
    TemplateType tmpl =
        TemplateType.builder()
            .setTemplateKind(TemplateKind.BASIC)
            .setContentKind(ElementContentKind.valueOf("div"))
            .setStrictHtml(true)
            .setParameters(
                ImmutableList.of(
                    TemplateType.Parameter.builder()
                        .setName("p")
                        .setKind(ParameterKind.PARAM)
                        .setType(StringType.getInstance())
                        .setRequired(true)
                        .setImplicit(false)
                        .build()))
            .setAllowExtraAttributes(true)
            .setReservedAttributes(ImmutableSet.of("class"))
            .setUseVariantType(StringType.getInstance())
            .setModifiable(true)
            .setModifying(false)
            .setLegacyDeltemplateNamespace("legacy.ns")
            .setDataAllCallSituations(ImmutableList.of())
            .setIdentifierForDebugging("ignored.debug.name")
            .build();

    FunctionType complex =
        FunctionType.of(
            ImmutableList.of(
                Parameter.of("named", namedRec),
                Parameter.of("proto", EMBEDDED_PROTO),
                Parameter.of("protoEnum", SOME_ENUM),
                Parameter.of("ve", VeType.of("soy.test.SomeEmbeddedMessage")),
                Parameter.of("lit", litA),
                Parameter.of("intersection", IntersectionType.of(ImmutableList.of(recA, recB))),
                Parameter.of("indexed", IndexedType.create(namedRec, litA)),
                Parameter.of("pick", PickType.create(recA, litA)),
                Parameter.of("omit", OmitType.create(recA, litA)),
                Parameter.of(
                    "exclude",
                    ExcludeType.create(
                        UnionType.of(StringType.getInstance(), IntType.getInstance()),
                        IntType.getInstance())),
                Parameter.of(
                    "extract",
                    ExtractType.create(
                        UnionType.of(StringType.getInstance(), IntType.getInstance()),
                        StringType.getInstance())),
                Parameter.of(
                    "nonNull",
                    NonNullableType.create(
                        UnionType.of(StringType.getInstance(), NullType.getInstance()))),
                Parameter.of(
                    "nonUndef",
                    NonUndefinedType.create(
                        UnionType.of(StringType.getInstance(), UndefinedType.getInstance()))),
                Parameter.of("tmpl", tmpl),
                Parameter.of("varargs", ListType.of(StringType.getInstance()), true)),
            BoolType.getInstance());

    Extern depsComplex = depsExternWithoutTransitiveHeaders("complexFn", complex);
    assertThat(ExternMethodNames.forExtern(depsComplex))
        .isEqualTo(ExternMethodNames.forExtern("complexFn", complex));
  }

  @Test
  public void forExtern_handlesUnserializablePrivateTypesWithoutThrowing() {
    FunctionType neverParam = fn(NeverType.getInstance());
    FunctionType listOfNever = fn(ListType.of(NeverType.getInstance()));
    FunctionType varArgsNever =
        FunctionType.of(
            ImmutableList.of(Parameter.of("xs", ListType.of(NeverType.getInstance()), true)),
            BoolType.getInstance());

    String neverName = ExternMethodNames.forExtern("priv", neverParam);
    String listOfNeverName = ExternMethodNames.forExtern("priv", listOfNever);

    assertThat(neverName).matches("^priv\\$[0-9a-f]{16}$");
    assertThat(ExternMethodNames.forExtern(astExtern("priv", neverParam))).isEqualTo(neverName);
    assertThat(listOfNeverName).matches("^priv\\$[0-9a-f]{16}$");
    assertThat(neverName).isNotEqualTo(listOfNeverName);
    assertThat(ExternMethodNames.forExtern("priv", varArgsNever)).isNotEqualTo(listOfNeverName);
    assertThat(listOfNeverName)
        .isNotEqualTo(
            ExternMethodNames.forExtern("priv", fn(ListType.of(UnknownType.getInstance()))));

    FunctionType neverReturn =
        FunctionType.of(
            ImmutableList.of(Parameter.of("x", StringType.getInstance())), NeverType.getInstance());
    String neverReturnName = ExternMethodNames.forExtern("priv", neverReturn);
    assertThat(neverReturnName).matches("^priv\\$[0-9a-f]{16}$");
    assertThat(ExternMethodNames.forExtern(astExtern("priv", neverReturn)))
        .isEqualTo(neverReturnName);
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
    CompilationUnit unit =
        CompilationUnit.newBuilder()
            .addFile(
                SoyFileP.newBuilder()
                    .setFilePath("dep.soy")
                    .setNamespace("ns.dep")
                    .addExterns(
                        ExternP.newBuilder()
                            .setName(name)
                            .setSignature(srcFn.toProto().getFunction())))
            .build();
    CompilationUnit roundTripped;
    try {
      roundTripped = CompilationUnit.parseFrom(unit.toByteArray());
    } catch (InvalidProtocolBufferException e) {
      throw new AssertionError(e);
    }
    FileSetMetadata metadata =
        Metadata.metadataForDeps(
            ImmutableList.of(CompilationUnitAndKind.create(SoyFileKind.DEP, roundTripped)),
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
