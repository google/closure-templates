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

package com.google.template.soy.passes;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static com.google.template.soy.passes.TypeNarrowingConditionVisitor.instanceOfIntersection;
import static com.google.template.soy.passes.TypeNarrowingConditionVisitor.instanceOfRemainder;
import static com.google.template.soy.testing.SharedTestUtils.buildAstStringWithPreview;

import com.google.common.base.Joiner;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.google.template.soy.base.SourceFilePath;
import com.google.template.soy.error.ErrorReporter;
import com.google.template.soy.exprtree.StringNode;
import com.google.template.soy.passes.ResolveExpressionTypesPass.AccumulatingTypeRegistry;
import com.google.template.soy.shared.restricted.SoyFunction;
import com.google.template.soy.soyparse.SoyFileParser;
import com.google.template.soy.soytree.ExternNode;
import com.google.template.soy.soytree.IfCondNode;
import com.google.template.soy.soytree.IfNode;
import com.google.template.soy.soytree.PrintNode;
import com.google.template.soy.soytree.SoyFileSetNode;
import com.google.template.soy.soytree.SoyNode;
import com.google.template.soy.soytree.SoyTreeUtils;
import com.google.template.soy.soytree.TemplateBasicNode;
import com.google.template.soy.soytree.TemplateElementNode;
import com.google.template.soy.soytree.defn.TemplateParam;
import com.google.template.soy.soytree.defn.TemplateStateVar;
import com.google.template.soy.testing.Example;
import com.google.template.soy.testing.ExampleExtendable;
import com.google.template.soy.testing.KvPair;
import com.google.template.soy.testing.ProtoMap;
import com.google.template.soy.testing.SomeExtension;
import com.google.template.soy.testing.SoyFileSetParserBuilder;
import com.google.template.soy.testing.correct.Proto2CorrectSemantics.Msg;
import com.google.template.soy.testing.correct.Proto2CorrectSemantics.Proto2ImplicitDefaults;
import com.google.template.soy.types.AnyType;
import com.google.template.soy.types.BoolType;
import com.google.template.soy.types.IntType;
import com.google.template.soy.types.ListType;
import com.google.template.soy.types.MapType;
import com.google.template.soy.types.NamedType;
import com.google.template.soy.types.NullType;
import com.google.template.soy.types.RecordType;
import com.google.template.soy.types.SoyType;
import com.google.template.soy.types.SoyType.Kind;
import com.google.template.soy.types.SoyTypeRegistry;
import com.google.template.soy.types.SoyTypeRegistryBuilder;
import com.google.template.soy.types.StringType;
import com.google.template.soy.types.UnionType;
import com.google.template.soy.types.UnknownType;
import com.google.template.soy.types.ast.TypeNode;
import com.google.template.soy.types.ast.TypeNodeConverter;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Unit tests for {@link ResolveExpressionTypesPass}. */
@RunWith(JUnit4.class)
public final class ResolveExpressionTypesPassTest {
  private static final SoyFunction ASSERT_TYPE_FUNCTION =
      new SoyFunction() {
        @Override
        public String getName() {
          return "assertType";
        }

        @Override
        public ImmutableSet<Integer> getValidArgsSizes() {
          return ImmutableSet.of(2);
        }
      };

  private static final Joiner NEWLINE = Joiner.on('\n');
  private SoyTypeRegistry typeRegistry;

  @Before
  public void setUp() {
    typeRegistry = SoyTypeRegistryBuilder.create();
  }

  @Test
  public void testOptionalParamTypes() {
    assertTypes(
        "{@param? pa: bool}",
        "{@param? pb: list<int>}",
        "{assertType('bool|undefined', $pa)}",
        "{assertType('list<int>|undefined', $pb)}");
  }

  @Test
  public void testState() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                constructElementFileSource(
                    "{@state pa:= true}",
                    "{@state pb:= [1,2,3]}",
                    "{@param pc: bool|null = null}",
                    "{@param pd: list<int>|null = null}",
                    "<div>",
                    "{assertType('bool', $pa)}",
                    "{assertType('list<int>', $pb)}",
                    "{assertType('bool|null', $pc)}",
                    "{assertType('list<int>|null', $pd)}",
                    "</div>"))
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .desugarHtmlNodes(false)
            .desugarIdomFeatures(false)
            .parse()
            .fileSet();
    assertTypes(soyTree);
    TemplateElementNode node = (TemplateElementNode) soyTree.getChild(0).getChild(0);

    List<TemplateStateVar> stateVars = node.getStateVars();
    assertThat(stateVars.get(0).defaultValue().getType()).isEqualTo(BoolType.getInstance());
    assertThat(stateVars.get(1).defaultValue().getType())
        .isEqualTo(ListType.of(IntType.getInstance()));

    List<TemplateParam> params = node.getParams();
    assertThat(params.get(0).defaultValue().getType()).isEqualTo(NullType.getInstance());
    assertThat(params.get(1).defaultValue().getType()).isEqualTo(NullType.getInstance());
  }

  @Test
  public void testFunctionPointerTypes() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                constructElementFileSource(
                    "{@param pFunc: (p: string) => string}",
                    "{@state sFunc := $pFunc}",
                    "<div>",
                    "{assertType('string', $pFunc('a'))}",
                    "{assertType('string', $sFunc('a'))}",
                    "{for $cFunc in [$pFunc]}",
                    "  {assertType('string', $cFunc('a'))}",
                    "{/for}",
                    "</div>"))
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .desugarHtmlNodes(false)
            .desugarIdomFeatures(false)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testDefaultParam() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                constructFileSource(
                    "{@param pa:= map('cats': true, 'dogs': false)}",
                    "{@param pb: string|null = null}",
                    "{assertType('map<string,bool>', $pa)}",
                    "{assertType('null|string', $pb)}"))
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();

    assertTypes(soyTree);

    TemplateBasicNode node = (TemplateBasicNode) soyTree.getChild(0).getChild(0);
    List<TemplateParam> params = node.getParams();
    assertThat(params.get(0).defaultValue().getType())
        .isEqualTo(MapType.of(StringType.getInstance(), BoolType.getInstance()));
    assertThat(params.get(1).defaultValue().getType()).isEqualTo(NullType.getInstance());
  }

  @Test
  public void testStateTypeInference() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forTemplateAndImports(
                constructElementSource(
                    "{@state pa:= true}",
                    "{@state pb:= [1,2,3]}",
                    "{@state proto:= ExampleExtendable()}",
                    "<div>",
                    "{assertType('bool', $pa)}",
                    "{assertType('list<int>', $pb)}",
                    "{assertType('example.ExampleExtendable', $proto)}",
                    "</div>"),
                ExampleExtendable.getDescriptor())
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .desugarHtmlNodes(false)
            .desugarIdomFeatures(false)
            .parse()
            .fileSet();
    assertTypes(soyTree);
    TemplateElementNode node =
        SoyTreeUtils.getAllNodesOfType(soyTree, TemplateElementNode.class).get(0);
    List<TemplateStateVar> stateVars = node.getStateVars();

    assertThat(stateVars.get(0).name()).isEqualTo("pa");
    assertThat(stateVars.get(0).type()).isEqualTo(BoolType.getInstance());

    assertThat(stateVars.get(1).name()).isEqualTo("pb");
    assertThat(stateVars.get(1).type()).isEqualTo(ListType.of(IntType.getInstance()));

    assertThat(stateVars.get(2).name()).isEqualTo("proto");
    assertThat(stateVars.get(2).type().toString())
        .isEqualTo(ExampleExtendable.getDescriptor().getFullName());
  }

  @Test
  public void testTypeOf() {
    assertTypes(
        "{@param pq: ?}",
        "{@param ps: string}",
        "{@param pr: [a:int, b:string, r: [l:list<int>]]}",
        "{assertType('string', $pq as typeof $ps)}",
        "{assertType('string|undefined', $pq as typeof $ps | undefined)}",
        "{assertType('int', $pq as typeof $pr.a)}",
        "{assertType('list<int>', $pq as typeof $pr.r.l)}");
  }

  @Test
  public void testDataRefTypes() {
    assertTypes(
        "{@param pa: bool}",
        "{@param pb: list<int>}",
        "{@param pe: map<int, map<int, string>>}",
        "{assertType('bool', $pa)}",
        "{assertType('list<int>', $pb)}",
        "{assertType('int', $pb[0])}",
        "{assertType('map<int,map<int,string>>', $pe)}",
        "{assertType('map<int,string>', $pe.get(0)!)}",
        "{assertType('string', $pe.get(1 + 1)!.get(2)!)}");
  }

  @Test
  public void testRecordTypes() {
    assertTypes(
        "{@param pa: [a:int, b:string]}",
        "{assertType('int', $pa.a)}",
        "{assertType('string', $pa.b)}");
  }

  @Test
  public void testDataRefTypesWithUnknown() {
    // Test that data with the 'unknown' type is allowed to function as a map or list.
    assertTypes(
        "{@param pa: ?}",
        "{@param pb: map<string, float>}",
        "{@param pc: map<int, string>}",
        "{assertType('?', $pa[0])}",
        "{assertType('?', $pa.xxx)}",
        "{assertType('?', $pa.xxx.yyy)}",
        "{assertType('float', $pb.get($pa)!)}",
        "{assertType('string', $pc.get($pa)!)}");
  }

  @Test
  public void testDataRefTypesError() {
    assertResolveExpressionTypesFails(
        "Method 'get' called with parameter types (int) but expected (string).",
        constructFileSource("{@param pa: map<string, float>}", "{$pa.get(0)}"));
  }

  @Test
  public void testRecordTypesError() {
    assertResolveExpressionTypesFails(
        "Undefined field 'c' for record type [a: int, bb: float]. Did you mean 'a'?",
        constructFileSource("{@param pa: [a:int, bb:float]}", "{$pa.c}"));
  }

  @Test
  public void testGetExtensionMethodTyping() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forTemplateAndImports(
                constructTemplateSource(
                    "{@param proto: ExampleExtendable}",
                    "{assertType('bool', $proto.getExtension(someBoolExtension))}",
                    "{assertType('int|undefined', $proto.getExtension("
                        + "SomeExtension.someExtensionField).getSomeExtensionNumOrUndefined())}"),
                ExampleExtendable.getDescriptor(),
                SomeExtension.getDescriptor(),
                Example.someBoolExtension.getDescriptor())
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testArithmeticOps() {
    assertTypes(
        "{@param pa: ?}",
        "{@param pi: int}",
        "{@param pf: float}",
        "{@param pn: number}",
        "{assertType('?', $pa + $pa)}",
        "{assertType('int', $pi + $pi)}",
        "{assertType('float', $pf + $pf)}",
        "{assertType('?', $pa - $pa)}",
        "{assertType('int', $pi - $pi)}",
        "{assertType('float', $pf - $pf)}",
        "{assertType('float', $pi - $pf)}",
        "{assertType('number', $pi - $pn)}",
        "{assertType('?', $pa * $pa)}",
        "{assertType('int', $pi * $pi)}",
        "{assertType('float', $pf * $pf)}",
        "{assertType('float', $pa / $pa)}",
        "{assertType('float', $pi / $pi)}",
        "{assertType('float', $pf / $pf)}",
        "{assertType('?', $pa % $pa)}",
        "{assertType('int', $pi % $pi)}",
        "{assertType('float', $pf % $pf)}",
        "{assertType('?', -$pa)}",
        "{assertType('int', -$pi)}",
        "{assertType('float', -$pf)}");
  }

  @Test
  public void testArithmeticTypesError() {
    assertResolveExpressionTypesFails(
        "Using arithmetic operator '/' on Soy types 'string' and 'string' is illegal.",
        constructFileSource("{'a' / 'b'}"));
  }

  @Test
  public void testStringConcatenation() {
    assertTypes(
        "{@param ps: string}",
        "{@param pi: int}",
        "{@param pf: float}",
        "{assertType('string', $ps + $ps)}",
        "{assertType('string', $ps + $pi)}",
        "{assertType('string', $ps + $pf)}",
        "{assertType('string', $pi + $ps)}",
        "{assertType('string', $pf + $ps)}");
  }

  @Test
  public void testLogicalOps() {
    assertTypes(
        "{@param pa: ?}",
        "{@param pi: int}",
        "{@param pf: float}",
        "{assertType('?', $pa && $pa)}",
        "{assertType('int', $pi && $pi)}",
        "{assertType('float', $pf && $pf)}",
        "{assertType('?', $pa || $pa)}",
        "{assertType('int', $pi || $pi)}",
        "{assertType('float', $pf || $pf)}",
        "{assertType('bool', !$pa)}",
        "{assertType('bool', !$pi)}",
        "{assertType('bool', !$pf)}");
  }

  @Test
  public void testComparisonOps() {
    assertTypes(
        "{@param pa: ?}",
        "{@param pi: int}",
        "{@param pf: float}",
        "{assertType('bool', $pa > $pa)}",
        "{assertType('bool', $pi > $pi)}",
        "{assertType('bool', $pf > $pf)}",
        "{assertType('bool', $pa >= $pa)}",
        "{assertType('bool', $pi >= $pi)}",
        "{assertType('bool', $pf >= $pf)}",
        "{assertType('bool', $pa < $pa)}",
        "{assertType('bool', $pi < $pi)}",
        "{assertType('bool', $pf < $pf)}",
        "{assertType('bool', $pa <= $pa)}",
        "{assertType('bool', $pi <= $pi)}",
        "{assertType('bool', $pf <= $pf)}",
        "{assertType('bool', $pa == $pa)}",
        "{assertType('bool', $pi == $pi)}",
        "{assertType('bool', $pf == $pf)}",
        "{assertType('bool', $pa != $pa)}",
        "{assertType('bool', $pi != $pi)}",
        "{assertType('bool', $pf != $pf)}");
  }

  @Test
  public void testNullCoalescingAndConditionalOps() {
    assertTypes(
        "{@param pa: ?}",
        "{@param pi: int}",
        "{@param pf: float}",
        "{@param? ni: int|null}",
        "{assertType('?', $pa ?? $pi)}",
        "{assertType('float|int', $pi ?? $pf)}",
        "{assertType('float|int', $pa ? $pi : $pf)}",
        "{assertType('int', $ni ?? 0)}");
  }

  @Test
  public void testNullCoalescingAndConditionalOps_complexCondition() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                constructFileSource(
                    "{@param? l: [a :int]|null}", "{assertType('int', $l?.a ?? 0)}"))
            .typeRegistry(typeRegistry)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testListLiteral() {
    assertTypes(
        "{@param pi: int}",
        "{@param pf: float}",
        "{let $list: [$pi, $pf]/}",
        "{assertType('list<float|int>', $list)}",
        "{assertType('int', length($list))}",
        "{assertType('list<float|int>', [1, 2, 3, ...$list])}",
        "{assertType('list<float|int|string>', [1, ...$list, 's'])}",
        "");
  }

  @Test
  public void testMapLiteral() {
    assertTypes(
        "{@param pi: int}",
        "{@param pf: float}",
        "{let $map: map(1: $pi, 2:$pf)/}",
        "{assertType('map<int,float|int>', $map)}");
  }

  @Test
  public void testMapLiteralWithStringKeysAsMap() {
    assertTypes(
        "{@param v1: int}",
        "{@param v2: string}",
        "{@param k1: string}",
        "{let $map: map($k1: $v1, 'b': $v2) /}",
        "{assertType('map<string,int|string>', $map)}");
  }

  @Test
  public void testMapLiteralWithStringLiteralKeysDoesNotCreateRecord() {
    assertTypes(
        "{@param pi: int}",
        "{@param pf: float}",
        // With the old map syntax, this would create a record type (see next test)
        "{let $map: map('a': $pi, 'b':$pf)/}",
        "{assertType('map<string,float|int>', $map)}");
  }

  @Test
  public void testRecordLiteralAsRecord() {
    typeRegistry = new AccumulatingTypeRegistry(typeRegistry);
    ((AccumulatingTypeRegistry) typeRegistry)
        .addTypeAlias(
            "Rec1",
            NamedType.create(
                "Rec1", "unused", RecordType.of(ImmutableMap.of("key", StringType.getInstance()))));

    assertTypes(
        "{@param pi: int}",
        "{@param pf: float}",
        "{@param pa: Rec1}",
        "{let $record: record(a: $pi, b: $pf)/}",
        "{assertType('[a: int, b: float]', $record)}",
        "{assertType('[a: int, b: float]', record(...$record))}",
        "{assertType('[a: int, b: float]', record(a: $pi, ...$record))}",
        "{assertType('[a: int, b: float]', record(a: $pf, ...$record))}",
        "{assertType('[a: float, b: float]', record(...$record, a: $pf))}",
        "{assertType('[key: string, a: float]', record(...$pa, a: $pf))}",
        "");
  }

  @Test
  public void testRecordLiteral_duplicateKeys() {
    ErrorReporter reporter = ErrorReporter.create();
    SoyFileSetParserBuilder.forFileContents(
            constructFileSource("{let $record: record(a: 1, a: 2)/}"))
        .errorReporter(reporter)
        .typeRegistry(typeRegistry)
        .parse()
        .fileSet();
    assertThat(Iterables.getOnlyElement(reporter.getErrors()).message())
        .isEqualTo("Duplicate argument 'a'.");
  }

  @Test
  public void testDataFlowTypeNarrowing() {
    assertTypes(
        "{@param? pa: bool}",
        "{@param pb: bool}",
        "{if $pa != null}",
        "  {assertType('bool', $pa)}", // #0 must be non-null
        "{/if}",
        "{if $pa == null}",
        "  {assertType('undefined', $pa)}", // #1 must be null
        "{else}",
        "  {assertType('bool', $pa)}", // #2 must be non-null
        "{/if}");
    assertTypes(
        "{@param? pa: bool}",
        "{@param pb: bool}",
        "{if $pa == null || $pb}",
        "  {assertType('bool|undefined', $pa)}", // #3 don't know
        "{else}",
        "  {assertType('bool', $pa)}", // #4 must be non-null
        "{/if}",
        "{if $pa == null && $pb}",
        "  {assertType('undefined', $pa)}", // #5 must be null
        "{else}",
        "  {assertType('bool|undefined', $pa)}", // #6 don't know
        "{/if}");
    assertTypes(
        "{@param? pa: bool|null}",
        "{@param pb: bool}",
        "{if null != $pa}", // Reverse order
        "  {assertType('bool', $pa)}", // #7 must be non-null
        "{/if}",
        "{if !($pa == null)}", // Not operator
        "  {assertType('bool', $pa)}", // #8 must be non-null
        "{/if}",
        "{if $pa}", // Implicit != null
        "  {assertType('bool', $pa)}", // #9 must be non-null
        "{/if}",
        "{if $pa && $pb}", // Implicit != null
        "  {assertType('bool', $pa)}", // #10 must be non-null
        "{/if}");
    assertTypes(
        "{@param pa: bool|null}",
        "{@param pb: bool}",
        "{if $pa}", // Chained conditions
        "{elseif $pb}",
        "  {assertType('bool|null', $pa)}", // #11 must be falsy
        "{else}",
        "  {assertType('bool|null', $pa)}", // #12 must be falsy
        "{/if}");
    assertTypes(
        "{@param? pa: bool}",
        "{@param pb: bool}",
        "{if $pa}", // Nested if
        "  {if $pa}",
        "    {assertType('bool', $pa)}", // #13 must be non-null
        "  {/if}",
        "{/if}");
    assertTypes(
        "{@param? pa: bool}",
        "{@param pb: bool}",
        "{if $pa != null}", // != null
        "  {assertType('bool', $pa)}", // #14 must be non-null
        "{else}",
        "  {assertType('undefined', $pa)}", // #15 must be null
        "{/if}");
    assertTypes(
        "{@param? pa: bool}",
        "{@param pb: bool}",
        "{if $pa == null}", // == null
        "  {assertType('undefined', $pa)}", // #16 must be null
        "{else}",
        "  {assertType('bool', $pa)}", // #17 must be non-null
        "{/if}");
    assertTypes(
        "{@param? pa: bool}",
        "{@param pb: bool}",
        "{if $pb || $pa == undefined}",
        "  {assertType('bool|undefined', $pa)}", // #18 don't know
        "{else}",
        "  {assertType('bool', $pa)}", // #19 must be non-null
        "{/if}");
    assertTypes(
        "{let $null: null /}",
        "{if $null == null || $null != null}",
        "  {assertType('null', $null)}", // #20  null type
        "{/if}",
        "{if $null}",
        "  {assertType('null', $null)}", // #21 null type (but this branch is dead)
        "{/if}",
        "");
    assertTypes(
        "{let $null: null /}",
        "{if $null == null}",
        "  {assertType('null', $null)}",
        "{else}",
        "  {assertType('never', $null)}",
        "{/if}",
        "");
    assertTypes(
        "{@param pa: string|null}",
        "{@param? pb: string}",
        "{if $pa != null && $pb != null}",
        "  {assertType('string', $pa)}",
        "  {assertType('string', $pb)}",
        "{else}",
        "  {assertType('null|string', $pa)}",
        "  {assertType('string|undefined', $pb)}",
        "{/if}",
        "",
        "{if $pa != null || $pb != null}",
        "  {assertType('null|string', $pa)}",
        "  {assertType('string|undefined', $pb)}",
        "{else}",
        "  {assertType('null', $pa)}",
        "  {assertType('undefined', $pb)}",
        "{/if}",
        "");
    assertTypes(
        "{@param? pa: string}",
        "{if $pa != null && $pa.length > 0}",
        "  {assertType('string', $pa)}",
        "{/if}",
        "",
        "{if ($pa == null || $pa.length != 1) || $pa.substring(1) == 'a'}",
        "  {assertType('string|undefined', $pa)}",
        "{/if}",
        "");
    assertTypes(
        "{@param? pa: string}",
        "{@param? pb: string}",
        "{if $pa && $pb}",
        "  {assertType('string', $pa)}",
        "  {assertType('string', $pb)}",
        "  {assertType('string', $pa && $pb)}",
        "{/if}");
    assertTypes(
        "{@param? pa: string}",
        "{if $pa && $pa.length > 0}",
        "  {assertType('string', $pa)}",
        "{/if}");
    assertTypes(
        "{@param pa: string|null}",
        "{@param pb: int|null}",
        "{assertType('int|null|string', $pa && $pb)}",
        "{assertType('int|null|string', $pa || $pb)}");
  }

  @Test
  public void testDataFlowTypeNarrowing_nullSafeChains() {
    assertTypes(
        "{@param r: [a: null|[b: null|[c: null|string]]]}",
        "{if $r.a?.b?.c}",
        "  {assertType('[b: [c: null|string]|null]', $r.a)}",
        "  {assertType('[c: null|string]', $r.a.b)}",
        "  {assertType('string', $r.a.b.c)}",
        "{/if}",
        "");
    assertTypes(
        "{@param r: [a: null|[b: null|string]]}",
        "{if $r.a?.b != null}",
        "  {assertType('[b: null|string]', $r.a)}",
        "  {assertType('string', $r.a.b)}",
        "{else}",
        "  {assertType('[b: null|string]|null', $r.a)}",
        "{/if}",
        "",
        "{if $r.a?.b?.length}",
        "  {assertType('[b: null|string]', $r.a)}",
        "  {assertType('string', $r.a.b)}",
        "{else}",
        "  {assertType('[b: null|string]|null', $r.a)}",
        "{/if}",
        "");
    assertTypes(
        "{@param r: [a?: [b?: string]]}",
        "{if $r.a?.b != null}",
        // "  {assertType('[b: string]', $r.a)}",
        "  {assertType('string', $r.a.b)}",
        "{else}",
        "  {assertType('[b?: string]|undefined', $r.a)}",
        "{/if}",
        "",
        "{if $r.a?.b?.length}",
        "  {assertType('[b?: string]', $r.a)}",
        "  {assertType('string', $r.a.b)}",
        "{else}",
        "  {assertType('[b?: string]|undefined', $r.a)}",
        "{/if}",
        "",
        "{if $r.a?.b !== undefined}",
        // "  {assertType('[b: string]', $r.a)}",
        "  {assertType('string', $r.a.b)}",
        "{else}",
        "  {assertType('[b?: string]|undefined', $r.a)}",
        "{/if}",
        "");
    assertTypes(
        "{@param? m: map<string, string>}",
        "{if $m?.get('a')}",
        "  {assertType('map<string,string>', $m)}",
        "  {assertType('string', $m?.get('a'))}",
        "  {assertType('string', $m.get('a'))}",
        "{else}",
        "  {assertType('map<string,string>|undefined', $m)}",
        "  {assertType('string|undefined', $m?.get('a'))}",
        "{/if}",
        "",
        "{if $m?.get('a') == 'b'}",
        "  {assertType('map<string,string>', $m)}",
        "  {assertType('string', $m.get('a'))}",
        "{else}",
        "  {assertType('map<string,string>|undefined', $m)}",
        "  {assertType('string|undefined', $m?.get('a'))}",
        "{/if}",
        "",
        "{if $m?.get('a') != 'b'}",
        "  {assertType('string|undefined', $m?.get('a'))}",
        "  {assertType('map<string,string>|undefined', $m)}",
        "{else}",
        "  {assertType('string|undefined', $m?.get('a'))}",
        "  {assertType('map<string,string>|undefined', $m)}",
        "{/if}",
        "",
        "{if $m?.get('a') == null}",
        "  {assertType('undefined', $m?.get('a'))}",
        "  {assertType('map<string,string>|undefined', $m)}",
        "{else}",
        "  {assertType('string', $m.get('a'))}",
        "  {assertType('map<string,string>', $m)}",
        "{/if}",
        "",
        "{if $m?.get('a') != null}",
        "  {assertType('string', $m.get('a'))}",
        "  {assertType('map<string,string>', $m)}",
        "{else}",
        "  {assertType('undefined', $m?.get('a'))}",
        "  {assertType('map<string,string>|undefined', $m)}",
        "{/if}",
        "");
    assertTypes(
        "{@param m: map<string, null|map<string, null|string>>}",
        "{if $m.get('a')?.get('b')}",
        "  {assertType('map<string,null|string>', $m.get('a'))}",
        "  {assertType('string', $m.get('a').get('b'))}",
        "  {assertType('map<string,null|string>', $m?.get('a'))}",
        "  {assertType('string', $m?.get('a').get('b'))}",
        "{else}",
        "  {assertType('null|string|undefined', $m?.get('a')?.get('b'))}",
        "{/if}",
        "");
  }

  @Test
  public void testDataFlowTypeNarrowing_nullSafeChains_allPermutations() {
    assertTypes(
        "{@param r: [a: null|[b: null|[c: null|string]]]}",
        "{if $r.a?.b?.c}",
        "  {assertType('[b: [c: null|string]|null]', $r.a)}",
        "  {assertType('[b: [c: null|string]|null]', $r?.a)}",
        "  {assertType('[c: null|string]', $r.a.b)}",
        "  {assertType('[c: null|string]', $r.a?.b)}",
        "  {assertType('[c: null|string]', $r?.a.b)}",
        "  {assertType('[c: null|string]', $r?.a?.b)}",
        "  {assertType('string', $r.a.b.c)}",
        "  {assertType('string', $r.a?.b?.c)}",
        "  {assertType('string', $r?.a.b.c)}",
        "  {assertType('string', $r.a?.b.c)}",
        "  {assertType('string', $r.a.b?.c)}",
        "  {assertType('string', $r?.a?.b.c)}",
        "  {assertType('string', $r?.a.b?.c)}",
        "  {assertType('string', $r?.a?.b?.c)}",
        "{/if}",
        "");
  }

  @Test
  public void testDataFlowTypeNarrowing_tripleEq() {
    assertTypes(
        "{@param? m: map<string, string|undefined>}",
        "{assertType('string|undefined', $m?.get('a'))}",
        "{if $m?.get('a') === undefined}",
        "  {assertType('undefined', $m?.get('a'))}",
        "  {assertType('map<string,string|undefined>|undefined', $m)}",
        "{else}",
        "  {assertType('string', $m?.get('a'))}",
        "  {assertType('map<string,string|undefined>', $m)}",
        "{/if}",
        "",
        "{if $m?.get('a') !== undefined}",
        "  {assertType('string', $m?.get('a'))}",
        "  {assertType('map<string,string|undefined>', $m)}",
        "{else}",
        "  {assertType('undefined', $m?.get('a'))}",
        "  {assertType('map<string,string|undefined>|undefined', $m)}",
        "{/if}",
        "");
    assertTypes(
        "{@param? m: map<string, string|null>}",
        "{if $m?.get('a') === null}",
        "  {assertType('null', $m?.get('a'))}",
        "  {assertType('map<string,null|string>', $m)}",
        "{else}",
        "  {assertType('string|undefined', $m?.get('a'))}",
        "  {assertType('map<string,null|string>|undefined', $m)}",
        "{/if}",
        "");
  }

  @Test
  public void testDataFlowTypeNarrowing_greaterLessThan() {
    assertTypes(
        "{@param? r: [a?: string]}",
        "{if $r?.a?.length > 0}",
        "  {assertType('string', $r.a)}",
        "{/if}",
        "{if $r?.a?.length < 0}",
        "  {assertType('string', $r.a)}",
        "{/if}",
        "{if $r?.a?.length >= 0}",
        "  {assertType('string|undefined', $r.a)}",
        "{/if}",
        "{if $r?.a?.length <= 0}",
        "  {assertType('string|undefined', $r.a)}",
        "{/if}",
        "");
  }

  @Test
  public void testDataFlowTypeNarrowing_complexExpressions() {
    assertTypes(
        "{@param map: map<string, int|null>}",
        "{@param record: " + "[a : [nullableInt : int|null, nullableBool : bool|null]|null]}",
        "{if $map.get('a')}",
        "  {assertType('int', $map.get('a'))}",
        "{/if}",
        "{if $record.a?.nullableInt}",
        "  {assertType('int', $record.a?.nullableInt)}",
        "{/if}",
        "");
    // Don't add |null to types for checks like this.
    assertTypes(
        "{@param s: string}",
        "{if $s == null || $s == 'a'}",
        "  {assertType('string', $s)}",
        "{else}",
        "  {assertType('string', $s)}",
        "{/if}",
        "");
  }

  @Test
  public void testDataFlowTypeNarrowing_deadExpression() {
    assertTypes(
        "{@param record: ?}",
        "{if $record.unknownField}",
        "  {assertType('?', $record.unknownField)}",
        "{else}",
        "  {if $record.unknownField}",
        // This code is dead, but we can't prove it
        "    {assertType('?', $record.unknownField)}",
        "  {/if}",
        "{/if}",
        "");
  }

  @Test
  public void testDataFlowTypeNarrowing_hasContent() {
    assertTypes(
        "{@param? h: html|null}",
        "{if hasContent($h)}",
        "  {assertType('html', $h)}",
        "{else}",
        "  {assertType('html|null|undefined', $h)}",
        "{/if}");
  }

  @Test
  public void testDataFlowTypeNarrowing_isTruthyNonEmpty() {
    assertTypes(
        "{@param? h: html|null}",
        "{if isTruthyNonEmpty($h)}",
        "  {assertType('html', $h)}",
        "{else}",
        "  {assertType('html|null|undefined', $h)}",
        "{/if}");
  }

  @Test
  public void testDataFlowTypeNarrowing_logicalExpressions() {
    assertTypes(
        "{@param? record: [active : bool|null]|null}",
        "{@param? selected: map<string,bool>|null}",
        "{@param? optString: string}",
        "{@param string: string}",
        "{@param ra: [a?: string, b?: string]}",
        "{@param rb: [b?: string]}",
        "{assertType('bool|map<string,bool>|null|undefined', $selected && $selected.get('a'))}",
        "{assertType('bool|undefined', $selected == null || $selected.get('a'))}",
        "{assertType('string', $optString || $string)}",
        "{assertType('[a?: string, b?: string]', $ra && $rb)}",
        "{if ($record.active != null) && (!$record.active)}",
        "  {assertType('bool', $record.active)}",
        "{/if}",
        "");
  }

  @Test
  public void testDataFlowTypeNarrowing_ignoredFunctions() {
    assertTypes(
        "{@param? param: string}",
        "{if Boolean($param)}",
        "  {assertType('string', $param)}",
        "{/if}",
        "{if undefinedToNullForMigration($param)}",
        "  {assertType('string', $param)}",
        "{/if}",
        "{if undefinedToNullForSsrMigration($param)}",
        "  {assertType('string', $param)}",
        "{/if}",
        "{if checkNotNull($param)}",
        "  {assertType('string', $param)}",
        "{/if}",
        "{if Boolean($param) != null}", // Boolean() ignored only in truthy narrowing.
        "  {assertType('string|undefined', $param)}",
        "{/if}",
        "{if undefinedToNullForMigration($param) != null}",
        "  {assertType('string', $param)}",
        "{/if}",
        "{if round($param)}", // non-special function takes a ? param.
        "  {assertType('string|undefined', $param)}",
        "{/if}",
        "");
  }

  @Test
  public void testDataFlowTypeNarrowingFailure() {
    // Test for places where type narrowing shouldn't work
    assertTypes(
        "{@param? pa: bool}",
        "{@param pb: bool}",
        "{if ($pa != null) != ($pb != null)}",
        "  {assertType('bool|undefined', $pa)}", // #0 don't know
        "{else}",
        "  {assertType('bool|undefined', $pa)}", // #1 don't know
        "{/if}",
        "{if $pa ?? $pb}",
        "  {assertType('bool|undefined', $pa)}", // #2 don't know
        "{/if}",
        "{if $pb ? $pa : false}",
        "  {assertType('bool|undefined', $pa)}", // #3 don't know
        "{/if}");
  }

  @Test
  public void testDataFlowTypeNarrowing_switch() {
    assertTypes(
        "{@param? p: string|bool|int}",
        "{switch $p}",
        "  {case 'str'}",
        "    {assertType('string', $p)}",
        "  {case true}",
        "    {assertType('bool', $p)}",
        "  {case 'str', 'str2'}",
        "    {assertType('string', $p)}",
        "  {case 'str', 8675309}",
        "    {assertType('int|string', $p)}",
        "  {default}",
        "    {assertType('bool|int|string|undefined', $p)}",
        "{/switch}");
    assertTypes(
        "{@param? p: string|bool|int|null}",
        "{switch $p}",
        "  {case null}",
        "    {assertType('null', $p)}",
        "  {default}",
        "    {assertType('bool|int|string|undefined', $p)}",
        "{/switch}");
    assertTypes(
        "{@param? p: string|bool|int|null}",
        "{switch $p}",
        "  {case 'str', null}",
        "    {assertType('null|string', $p)}",
        "  {case undefined}",
        "    {assertType('undefined', $p)}",
        "  {default}",
        "    {assertType('bool|int|string', $p)}",
        "{/switch}");
    assertTypes(
        "{@param p: number}",
        "{switch $p}",
        "  {case 1}",
        "    {assertType('number', $p)}",
        "  {case 1.1}",
        "    {assertType('number', $p)}",
        "  {default}",
        "    {assertType('number', $p)}",
        "{/switch}");
  }

  @Test
  public void testConditionalOperatorDataFlowTypeNarrowing() {
    assertTypes(
        "{@param? pa: bool|null}",
        "{@param pb: bool}",
        "{@param pc: [a : int|null]}",
        "{assertType('bool', $pa ? $pa : $pb)}", // #0 must be non-null
        "{assertType('bool', $pa != null ?? $pb)}", // #1 must be non-null
        "{assertType('bool', $pa ?? $pb)}", // #2 must be non-null (re-written to ($pa != null ? $pa
        // : $pb))
        "{assertType('int', $pc.a ? $pc.a : 0)}",
        "{if !$pc.a}{assertType('int|null', $pc.a)}{/if}");
  }

  @Test
  public void testBuiltinFunctionTyping() {
    assertTypes(
        "{@inject list: list<int|null>}",
        "{for $item in $list}",
        "   {assertType('int|null', $item)}",
        "   {assertType('int', checkNotNull($item))}",
        "   {assertType('string', css('foo'))}",
        "   {assertType('string', xid('bar'))}",
        "{/for}");
  }

  @Test
  public void testAsOperator() {
    assertTypes(
        "{@param union: float|int|string}",
        "{@param b: bool}",
        "{assertType('float|int', $union as float|int)}",
        "{assertType('string', $union as string)}",
        "{assertType('bool', $union as any as bool)}",
        // precedence:
        "{assertType('int|string', $b ? 1 : $union as string)}",
        "{assertType('string', ($b ? 1 : $union) as string)}",
        "");
  }

  @Test
  public void testInstanceOfOperator() {
    assertTypes(
        "{@param unk: ?}",
        "{if $unk instanceof string}",
        "  {assertType('string', $unk)}",
        "{else}",
        "  {assertType('?', $unk)}",
        "{/if}",
        "");
    assertTypes(
        "{@param union: string|float|int}",
        "{if $union instanceof string}",
        "  {assertType('string', $union)}",
        "{elseif $union instanceof number}",
        "  {assertType('float|int', $union)}",
        "{else}",
        "  {assertType('never', $union)}",
        "{/if}",
        "");
    assertTypes(
        "{@param union: string|Message|bool}",
        "{if $union instanceof string || $union instanceof bool}",
        "  {assertType('bool|string', $union)}",
        "{else}",
        "  {assertType('Message', $union)}",
        "{/if}",
        "");
    assertTypes(
        "{@param union: map<string, string>|map<int, string>|list<int>}",
        "{if $union instanceof map}",
        "  {assertType('map<int,string>|map<string,string>', $union)}",
        "{else}",
        "  {assertType('list<int>', $union)}",
        "{/if}",
        "");

    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forTemplateAndImports(
                constructTemplateSource(
                    "{@param proto: Message}",
                    "{@param union: KvPair|ProtoMap}",
                    "{if $proto instanceof ExampleExtendable}",
                    "  {assertType('example.ExampleExtendable', $proto)}",
                    "{else}",
                    "  {assertType('Message', $proto)}",
                    "{/if}",
                    "{if $union instanceof KvPair}",
                    "  {assertType('example.KvPair', $union)}",
                    "{else}",
                    "  {assertType('example.ProtoMap', $union)}",
                    "{/if}",
                    "{if $union instanceof Message}",
                    "  {assertType('example.KvPair|example.ProtoMap', $union)}",
                    "{else}",
                    "  {assertType('never', $union)}",
                    "{/if}",
                    ""),
                ExampleExtendable.getDescriptor(),
                KvPair.getDescriptor(),
                ProtoMap.getDescriptor())
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testInstanceOfTypeLogic() {
    assertInstanceOfImplies("?", "string", "string");
    assertInstanceOfImplies("any", "string", "string");
    assertInstanceOfImplies("uri", "trusted_resource_uri", "trusted_resource_uri");
    assertInstanceOfImplies("trusted_resource_uri", "uri", "trusted_resource_uri");
    assertInstanceOfImplies("uri|string", "trusted_resource_uri", "trusted_resource_uri");
    assertInstanceOfImplies("trusted_resource_uri|string", "uri", "trusted_resource_uri");
    assertInstanceOfImplies("bool|string", "string", "string");
    assertInstanceOfImplies("bool", "string", "never");
    assertInstanceOfImplies("bool|string", "uri", "never");
    assertInstanceOfImplies("list<string>|bool", "list<any>", "list<string>");

    assertNotInstanceOfImplies("?", "string", "?");
    assertNotInstanceOfImplies("any", "string", "any");
    assertNotInstanceOfImplies("uri", "trusted_resource_uri", "uri");
    assertNotInstanceOfImplies("trusted_resource_uri", "uri", "never");
    assertNotInstanceOfImplies("uri|string", "trusted_resource_uri", "uri|string");
    assertNotInstanceOfImplies("trusted_resource_uri|string", "uri", "string");
    assertNotInstanceOfImplies("bool|string", "string", "bool");
    assertNotInstanceOfImplies("bool|string", "uri", "bool|string");
    assertNotInstanceOfImplies("string", "string", "never");
  }

  private void assertInstanceOfImplies(String exprType, String operandType, String expectedType) {
    assertThat(instanceOfIntersection(parseSoyType(exprType), parseSoyType(operandType)))
        .isEqualTo(parseSoyType(expectedType));
  }

  private void assertNotInstanceOfImplies(
      String exprType, String operandType, String expectedType) {
    assertThat(instanceOfRemainder(parseSoyType(exprType), parseSoyType(operandType)))
        .isEqualTo(parseSoyType(expectedType));
  }

  @Test
  public void testProtoTyping() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forTemplateAndImports(
                constructTemplateSource(
                    "{let $proto: ExampleExtendable() /}",
                    "{assertType('example.ExampleExtendable', $proto)}",
                    "{assertType('string', $proto.getSomeString())}",
                    "{assertType('string|undefined', $proto.getSomeStringOrUndefined())}",
                    "{assertType('int|undefined', $proto.getSomeNumNoDefaultOrUndefined())}",
                    "{assertType('example.SomeEmbeddedMessage|undefined',"
                        + " $proto.getSomeEmbeddedMessage())}",
                    "",
                    "{let $protoCorrect: Proto2ImplicitDefaults() /}",
                    "{assertType('string', $protoCorrect.getString())}",
                    "{assertType('string|undefined', $protoCorrect.getStringOrUndefined())}"

                    ),
                ExampleExtendable.getDescriptor(),
                Proto2ImplicitDefaults.getDescriptor())
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testProto64BitIntTyping() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forTemplateAndImports(
                constructTemplateSource(
                    "{let $proto: ExampleExtendable(longWithDefaultJsType: 0) /}",
                    "{assertType('gbigint|undefined',"
                        + " $proto.getLongWithDefaultJsTypeOrUndefined())}"
                    ),
                ExampleExtendable.getDescriptor(),
                Proto2ImplicitDefaults.getDescriptor())
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testBadForEach() {
    assertResolveExpressionTypesFails(
        "Cannot iterate over $p of type int.",
        constructFileSource("{@param p: int}", "{for $item in $p}{/for}"));
    assertResolveExpressionTypesFails(
        "Cannot iterate over $p of type int|string.",
        constructFileSource("{@param p: int|string}", "{for $item in $p}{/for}"));
    assertResolveExpressionTypesFails(
        "Cannot iterate over $p of type list<string>|string|uri.",
        constructFileSource("{@param p: list<string>|string|uri}", "{for $item in $p}{/for}"));
  }

  @Test
  public void testInjectedParamTypes() {
    assertTypes(
        "{@inject pa: bool}",
        "{@inject? pb: list<int>}",
        "{assertType('bool', $pa)}",
        "{assertType('list<int>|undefined', $pb)}");
  }

  @Test
  public void testConcatLists() {
    assertTypes(
        "{assertType('list<string>', ['1'].concat(['2']))}",
        "{assertType('list<int>', [1].concat([2]))}",
        "{assertType('list<int>', [1].concat([]))}",
        "{assertType('list<int>', [].concat([1]))}",
        "{assertType('list<int>', (true ? [] : [1]).concat([2]))}",
        "{assertType('list<?>', [].concat([]))}",
        "{assertType('list<int|string>', [1].concat([\"2\"]))}");
  }

  @Test
  public void testLowestCommonLists() {
    assertTypes(
        "{@param b: bool}",
        "{@param any_list: list<any>}",
        "{@param unknown_list: list<?>}",
        "{@param string_list: list<string>}",
        "{@param? opt_string_list: list<string>}",
        "{assertType('list<any>', $b ? $any_list : $string_list)}",
        "{assertType('list<?>', $b ? $unknown_list : $string_list)}",
        "{assertType('list<?>', $b ? $unknown_list : $any_list)}", // TS any (Soy ?) wins.
        "{assertType('list<string>', $b ? $string_list : [])}",
        "{assertType('list<string>', $opt_string_list ?? [])}");
  }

  @Test
  public void testConcatMaps() {
    assertTypes(
        "{assertType('map<string,string>', map('1' : '2').concat(map('3':'4')))}",
        "{assertType('map<int,int>', map(1: 2).concat(map(3: 4)))}",
        "{assertType('map<int,int>', map(1: 2).concat(map()))}",
        "{assertType('map<int,int>', map().concat(map(3: 4)))}",
        "{assertType('map<int,int>', map().concat(true ? map() : map(3: 4)))}",
        "{assertType('map<int,int>', (true ? map() : map(1:2)).concat(map()))}",
        "{assertType('map<?,?>', map().concat(map()))}",
        "{assertType('map<int,int|string>', map(1: '2').concat(map(3: 4)))}");
  }

  @Test
  public void testMapKeys() {
    assertTypes(
        "{@param m: map<string, int>}",
        "{assertType('list<string>', $m.keys())}",
        "{assertType('list<?>', map().keys())}",
        "");
  }

  @Test
  public void testMapToLegacyObjectMap() {
    assertTypes(
        "{@param m: map<string, int>}",
        "{assertType('legacy_object_map<string,int>', mapToLegacyObjectMap($m))}",
        "{assertType('legacy_object_map<?,?>', mapToLegacyObjectMap(map()))}",
        "");
  }

  @Test
  public void testVeDataLiteral() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forTemplateAndImports(
                "{const VeData = ve_def('VeData', 1, ExampleExtendable) /}"
                    + "{const VeNoData = ve_def('VeNoData', 2) /}"
                    + constructTemplateSource(
                        "{assertType('ve_data', ve_data(VeData, ExampleExtendable()))}",
                        "{assertType('ve_data', ve_data(VeNoData, null))}"),
                ExampleExtendable.getDescriptor())
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testErrorMessagesInUnionTypes() {
    assertResolveExpressionTypesFails(
        "Type float does not support bracket access.",
        constructFileSource("{@param p: float|int}", "{$p[1]}"));

    assertResolveExpressionTypesFails(
        "Field 'a' does not exist on type float.",
        constructFileSource("{@param p: float|int}", "{$p.a}"));
  }

  @Test
  public void testTypeNarrowingError() {
    assertResolveExpressionTypesFails(
        "Cannot narrow expression of type 'string' to 'null|undefined'.",
        constructFileSource(
            "{@param p: [a: string]}",
            "{if $p.a != null}",
            "  x: {$p.a}",
            "{else}",
            "  y: {$p.a}",
            "{/if}"));
  }

  @Test
  public void testTypeParser() {
    SoyType type = parseSoyType("string");
    assertThat(type).isEqualTo(StringType.getInstance());
    type = parseSoyType("int");
    assertThat(type).isEqualTo(IntType.getInstance());
    type = parseSoyType("list<any>");
    assertThat(type.getKind()).isEqualTo(SoyType.Kind.LIST);
    assertThat(((ListType) type).getElementType()).isEqualTo(AnyType.getInstance());
    type = parseSoyType("map<string, ?>");
    assertThat(type.getKind()).isEqualTo(Kind.MAP);
    assertThat(((MapType) type).getKeyType()).isEqualTo(StringType.getInstance());
    assertThat(((MapType) type).getValueType()).isEqualTo(UnknownType.getInstance());
  }

  @Test
  public void testNonNullAssertion() {
    assertTypes(
        "{@param? i: int}",
        "{@param? n: int|null}",
        "{@param b: bool}",
        "{@param r: [a: null|[b: null|[c: null|string]]]}",
        "{assertType('int', $i!)}",
        "{assertType('int|null', $i != null ? $i! : null)}",
        "{assertType('string', $r.a.b.c!)}",
        "{assertType('[c: null|string]', $r.a.b!)}",
        "{assertType('int', $i ?? $n!)}",
        "{assertType('int', ($b ? $i : $n)!)}",
        "{assertType('int|undefined', $b ? $i : $n!)}",
        "{assertType('[c: null|string]|null|undefined', $r!.a?.b)}",
        "{assertType('[c: null|string]|null', $r?.a!.b)}",
        "{assertType('string', $r?.a.b.c!)}",
        "{assertType('null|string', $r!.a!.b!.c)}");
  }

  @Test
  public void testNullableExternRefinement() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                Joiner.on('\n')
                    .join(
                        "{namespace ns}",
                        "",
                        "{extern returnsNullable: () => string|null}",
                        "  {jsimpl namespace=\"this.is.not.real\" function=\"notReal\" /}",
                        "{/extern}",
                        "",
                        "{template aaa}",
                        "  {@param? nullableString: string|null}",
                        "",
                        "  {assertType('string', returnsNullable() ?? '')}",
                        "{/template}"))
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testImplicitTypeInExternCall() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {extern e1: (s: implicit) => implicit}
                  {autoimpl}
                    {return $s.substring(1) /}
                  {/autoimpl}
                {/extern}

                {template aaa}
                  {assertType('string', e1('abc'))}
                {/template}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testImplicitTypeInExternBind() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {extern e1: (s: implicit) => implicit}
                  {autoimpl}
                    {return $s.substring(1) /}
                  {/autoimpl}
                {/extern}

                {template aaa}
                  {let $bc: e1.bind('abc') /}
                  {assertType('string', $bc())}
                {/template}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testImplicitTypeInTemplateCall() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {template t1 kind='text' visibility='private'}
                  {@param s: implicit}
                  {$s.substring(1)}
                {/template}

                {template aaa}
                  {let $text}
                    {call t1}
                      {param s: 'abc'/}
                    {/call}
                  {/let}
                  {assertType('string', $text)}
                {/template}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testImplicitTypeInTemplateShortFormCall() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {template t1 kind='text' visibility='private'}
                  {@param s: implicit}
                  {$s.substring(1)}
                {/template}

                {template aaa}
                  {let $text: t1(s: 'abc') /}
                  {assertType('string', $text)}
                {/template}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testImplicitTypeInTemplateBind() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {template t1 kind='text' visibility='private'}
                  {@param s1: implicit}
                  {@param s2: string}
                  {$s1.substring(1)}{$s2.substring(1)}
                {/template}

                {template aaa}
                  {let $bc: t1.bind(record(s1: 'abc')) /}
                  {let $text: $bc(s2: 'xyz') /}
                  {assertType('string', $text)}
                {/template}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testImplicitTypeParamCanByNullish() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {template t1 kind='text' visibility='private'}
                  {@param s1: implicit}
                  {@param s2: implicit}
                  {assertType('null', $s1)}
                  {assertType('undefined', $s2)}
                {/template}

                {template aaa}
                  {t1(s1: null, s2: undefined)}
                {/template}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testImplicitReturnTypeInExternWithoutImplicitParams() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {extern definedBefore: () => implicit}
                  {autoimpl}
                    {return 'before' /}
                  {/autoimpl}
                {/extern}

                {template calls}
                  {assertType('string', definedBefore())}
                  {assertType('string', definedAfter())}
                {/template}

                {extern definedAfter: () => implicit}
                  {autoimpl}
                    {return 'after' /}
                  {/autoimpl}
                {/extern}

                {extern withParams: (n: int, s: string) => implicit}
                  {autoimpl}
                    {return $n > 0 ? $n : $s /}
                  {/autoimpl}
                {/extern}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);

    List<ExternNode> externs = SoyTreeUtils.allNodesOfType(soyTree, ExternNode.class).toList();
    assertThat(externs.get(0).getType().getReturnType()).isEqualTo(StringType.getInstance());
    assertThat(externs.get(1).getType().getReturnType()).isEqualTo(StringType.getInstance());
    assertThat(externs.get(2).getType().getReturnType())
        .isEqualTo(UnionType.of(ImmutableList.of(StringType.getInstance(), IntType.getInstance())));
  }

  @Test
  public void testImplicitReturnExternCallingImplicitReturnExtern() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {extern calleeBefore: () => implicit}
                  {autoimpl}
                    {return 'before' /}
                  {/autoimpl}
                {/extern}

                {extern caller: () => implicit}
                  {autoimpl}
                    {let $b: calleeBefore() /}
                    {let $a: calleeAfter() /}
                    {let $unused1: assertType('string', $b) /}
                    {let $unused2: assertType('int', $a) /}
                    {return $b + $a /}
                  {/autoimpl}
                {/extern}

                {extern calleeAfter: () => implicit}
                  {autoimpl}
                    {return 1 /}
                  {/autoimpl}
                {/extern}

                {template calls}
                  {assertType('string', caller())}
                {/template}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testImplicitParamAndReturnExternCallingImplicitParamAndReturnExtern() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {extern calleeBefore: (s: implicit) => implicit}
                  {autoimpl}
                    {return $s.substring(1) /}
                  {/autoimpl}
                {/extern}

                {extern caller: (s: implicit) => implicit}
                  {autoimpl}
                    {let $b: calleeBefore($s) /}
                    {let $a: calleeAfter($s) /}
                    {let $unused1: assertType('string', $b) /}
                    {let $unused2: assertType('int', $a) /}
                    {return $b + $a /}
                  {/autoimpl}
                {/extern}

                {extern calleeAfter: (s: implicit) => implicit}
                  {autoimpl}
                    {return $s.length /}
                  {/autoimpl}
                {/extern}

                {template calls}
                  {assertType('string', caller('hello'))}
                {/template}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testConstCallingImplicitReturnExtern() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {extern calleeBefore: () => implicit}
                  {autoimpl}
                    {return 'before' /}
                  {/autoimpl}
                {/extern}

                {const C = calleeBefore() + calleeAfter() /}

                {extern calleeAfter: () => implicit}
                  {autoimpl}
                    {return 1 /}
                  {/autoimpl}
                {/extern}

                {template calls}
                  {assertType('string', C)}
                {/template}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testUndefinedToNullForMigration() {
    assertTypes(
        "{@param s1: string}",
        "{@param s2: string|undefined}",
        "{@param? s3: string|null}",
        "{@param? s4: string|null|undefined}",
        "{assertType('string', undefinedToNullForMigration($s1))}",
        "{assertType('null|string', undefinedToNullForMigration($s2))}",
        "{assertType('null|string', undefinedToNullForMigration($s3))}",
        "{assertType('null|string', undefinedToNullForMigration($s4))}",
        "{assertType('string', undefinedToNullForSsrMigration($s1))}",
        "{assertType('null|string', undefinedToNullForSsrMigration($s2))}",
        "{assertType('null|string', undefinedToNullForSsrMigration($s3))}",
        "{assertType('null|string', undefinedToNullForSsrMigration($s4))}");
  }

  @Test
  public void testNarrowingFullAccessChain() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forTemplateAndImports(
                constructTemplateSource(
                    "{@param p: Msg}",
                    "{if $p.getP()?.getP()?.getName()}",
                    "  {$p.getP()?.getP()?.getName()}",
                    "{/if}"),
                Msg.getDescriptor())
            .parse()
            .fileSet();
    TemplateBasicNode node = (TemplateBasicNode) soyTree.getChild(0).getChild(1);
    IfNode ifNode = (IfNode) node.getChild(0);
    IfCondNode ifCondNode = (IfCondNode) ifNode.getChild(0);
    PrintNode printNode = (PrintNode) ifCondNode.getChild(0);
    assertThat(buildAstStringWithPreview(printNode.getExpr().getRoot()))
        .isEqualTo(
            NEWLINE.join(
                "NULL_SAFE_ACCESS_NODE: string: $p.getP()?.getP()?.getName()",
                "  METHOD_CALL_NODE: *.correct.Msg: $p.getP()",
                "    VAR_REF_NODE: *.correct.Msg: $p",
                "  NULL_SAFE_ACCESS_NODE: string: (undefined).getP()?.getName()",
                "    METHOD_CALL_NODE: *.correct.Msg:" + " (undefined).getP()",
                "      GROUP_NODE: *.correct.Msg: (undefined)",
                "        UNDEFINED_NODE: undefined: undefined",
                "    METHOD_CALL_NODE: string: (undefined).getName()",
                "      GROUP_NODE: *.correct.Msg: (undefined)",
                "        UNDEFINED_NODE: undefined: undefined",
                ""));
  }

  @Test
  public void testNarrowingFullAccessChainMixed() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forTemplateAndImports(
                constructTemplateSource(
                    "{@param p: Msg}",
                    "{if $p.getReadonlyP().getP()?.getReadonlyP().getP()?.getReadonlyP().getName()}",
                    "  {$p.getReadonlyP().getP()?.getReadonlyP().getP()?.getReadonlyP().getName()}",
                    "{/if}"),
                Msg.getDescriptor())
            .parse()
            .fileSet();
    TemplateBasicNode node = (TemplateBasicNode) soyTree.getChild(0).getChild(1);
    IfNode ifNode = (IfNode) node.getChild(0);
    IfCondNode ifCondNode = (IfCondNode) ifNode.getChild(0);
    PrintNode printNode = (PrintNode) ifCondNode.getChild(0);
    assertThat(buildAstStringWithPreview(printNode.getExpr().getRoot()))
        .isEqualTo(
            NEWLINE.join(
                "NULL_SAFE_ACCESS_NODE: string:"
                    + " $p.getReadonlyP().getP()?.getReadonlyP().getP()?.getReadonlyP().getName()",
                "  METHOD_CALL_NODE: *.correct.Msg: $p.getReadonlyP().getP()",
                "    METHOD_CALL_NODE: *.correct.Msg: $p.getReadonlyP()",
                "      VAR_REF_NODE: *.correct.Msg: $p",
                "  NULL_SAFE_ACCESS_NODE: string:"
                    + " (undefined).getReadonlyP().getP()?.getReadonlyP().getName()",
                "    METHOD_CALL_NODE: *.correct.Msg: (undefined).getReadonlyP().getP()",
                "      METHOD_CALL_NODE: *.correct.Msg: (undefined).getReadonlyP()",
                "        GROUP_NODE: *.correct.Msg: (undefined)",
                "          UNDEFINED_NODE: undefined: undefined",
                "    METHOD_CALL_NODE: string: (undefined).getReadonlyP().getName()",
                "      METHOD_CALL_NODE: *.correct.Msg: (undefined).getReadonlyP()",
                "        GROUP_NODE: *.correct.Msg: (undefined)",
                "          UNDEFINED_NODE: undefined: undefined",
                ""));
  }

  private SoyType parseSoyType(String type) {
    return parseSoyType(type, ErrorReporter.exploding());
  }

  private SoyType parseSoyType(String type, ErrorReporter errorReporter) {
    TypeNode parsed =
        SoyFileParser.parseType(
            type, SourceFilePath.forTest("com.google.foo.bar.FakeSoyFunction"), errorReporter);
    return TypeNodeConverter.builder(errorReporter)
        .setTypeRegistry(typeRegistry)
        .build()
        .resolve(parsed);
  }

  /**
   * Helper function that constructs a boilerplate template given a list of body statements to
   * insert into the middle of the template. The body statements will be indented and separated with
   * newlines.
   *
   * @param body The body statements.
   * @return The combined template.
   */
  private static String constructFileSource(String... body) {
    return "{namespace ns}\n" + constructTemplateSource(body);
  }

  private static String constructTemplateSource(String... body) {
    return "/***/\n"
        + "{template aaa}\n"
        + "  "
        + Joiner.on("\n   ").join(body)
        + "\n"
        + "{/template}\n";
  }

  /**
   * Helper function that constructs a boilerplate template given a list of body statements to
   * insert into the middle of the template. The body statements will be indented and separated with
   * newlines.
   *
   * @param body The body statements.
   * @return The combined template.
   */
  private static String constructElementFileSource(String... body) {
    return "{namespace ns}\n" + constructElementSource(body);
  }

  private static String constructElementSource(String... body) {
    return "" + "/***/\n" + "{element aaa}\n" + Joiner.on("\n   ").join(body) + "{/element}\n";
  }

  /**
   * Assertions function that checks to make sure that name resolution fails with the expected
   * exception.
   *
   * @param fileContent The template source.
   * @param expectedError The expected failure message (a substring).
   */
  private void assertResolveExpressionTypesFails(String expectedError, String fileContent) {
    ErrorReporter errorReporter = ErrorReporter.create();
    SoyFileSetParserBuilder.forFileContents(fileContent)
        .errorReporter(errorReporter)
        .typeRegistry(typeRegistry)
        .parse();
    assertThat(errorReporter.getErrors()).hasSize(1);
    assertThat(errorReporter.getErrors().get(0).message()).isEqualTo(expectedError);
  }

  @Test
  public void testRegexpLiteral() {
    assertTypes(
        "{@param rParam: regexp}",
        "{let $r: /hello.*world/g /}",
        "{assertType('regexp', $r)}",
        "{assertType('regexp', $rParam)}",
        "{assertType('regexp', /foo\\/bar/i)}",
        "{assertType('regexp', /[a-z]/)}");
  }

  @Test
  public void testExternTrailingUndefinableParamsOptional() {
    String soy =
        "{namespace ns}\n"
            + "{type MaybeInt = int | undefined /}\n"
            + "{extern optAll: (a: int | undefined, b: undefined) => string}\n"
            + "  {jsimpl namespace=\"ns\" function=\"optAll\" /}\n"
            + "{/extern}\n"
            + "{extern optTrail: (a: string, b: MaybeInt, c: bool | undefined) => int}\n"
            + "  {jsimpl namespace=\"ns\" function=\"optTrail\" /}\n"
            + "{/extern}\n"
            + "{extern optMid: (a: int | undefined, b: string, c: bool | undefined) => int}\n"
            + "  {jsimpl namespace=\"ns\" function=\"optMid\" /}\n"
            + "{/extern}\n"
            + "{extern optVarArgs: (a: string | undefined, ...rest: list<int>) => int}\n"
            + "  {jsimpl namespace=\"ns\" function=\"optVarArgs\" /}\n"
            + "{/extern}\n"
            + "{extern optImplicit: (a: implicit, b: string | undefined) => implicit}\n"
            + "  {autoimpl}\n"
            + "    {return $a /}\n"
            + "  {/autoimpl}\n"
            + "{/extern}\n"
            + "{template aaa}\n"
            + "  {assertType('string', optAll())}\n"
            + "  {assertType('string', optAll(1))}\n"
            + "  {assertType('string', optAll(1, undefined))}\n"
            + "  {assertType('int', optTrail('x'))}\n"
            + "  {assertType('int', optTrail('x', 2))}\n"
            + "  {assertType('int', optTrail('x', 2, true))}\n"
            + "  {assertType('int', optMid(undefined, 'y'))}\n"
            + "  {assertType('int', optVarArgs('z'))}\n"
            + "  {assertType('int', optImplicit(42))}\n"
            + "{/template}\n";
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(soy)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .typeRegistry(typeRegistry)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testExternTrailingUndefinableParamsErrors() {
    assertResolveExpressionTypesFails(
        "Parameter types, '', do not satisfy the function signature, 'int|undefined, string,"
            + " bool|undefined'.",
        "{namespace ns}\n"
            + "{extern optMid: (a: int | undefined, b: string, c: bool | undefined) => int}\n"
            + "  {jsimpl namespace=\"ns\" function=\"optMid\" /}\n"
            + "{/extern}\n"
            + "{template aaa}\n"
            + "  {optMid()}\n"
            + "{/template}\n");

    assertResolveExpressionTypesFails(
        "Parameter types, 'undefined', do not satisfy the function signature,"
            + " 'int|undefined, string, bool|undefined'.",
        "{namespace ns}\n"
            + "{extern optMid: (a: int | undefined, b: string, c: bool | undefined) => int}\n"
            + "  {jsimpl namespace=\"ns\" function=\"optMid\" /}\n"
            + "{/extern}\n"
            + "{template aaa}\n"
            + "  {optMid(undefined)}\n"
            + "{/template}\n");

    assertResolveExpressionTypesFails(
        "Parameter types, '', do not satisfy the function signature,"
            + " 'string|undefined, list<int>'.",
        "{namespace ns}\n"
            + "{extern optVarArgs: (a: string | undefined, ...rest: list<int>) => int}\n"
            + "  {jsimpl namespace=\"ns\" function=\"optVarArgs\" /}\n"
            + "{/extern}\n"
            + "{template aaa}\n"
            + "  {optVarArgs()}\n"
            + "{/template}\n");
  }

  @Test
  public void testExternOverloadPrefersExactArity() {
    String soy =
        "{namespace ns}\n"
            + "{extern f: (a: int) => int}\n"
            + "  {jsimpl namespace=\"ns\" function=\"f\" /}\n"
            + "{/extern}\n"
            + "{extern f: (a: int, b: string | undefined) => int}\n"
            + "  {jsimpl namespace=\"ns\" function=\"f\" /}\n"
            + "{/extern}\n"
            + "{template aaa}\n"
            + "  {assertType('int', f(1))}\n"
            + "  {assertType('int', f(1, 's'))}\n"
            + "  {assertType('int', f(1, undefined))}\n"
            + "{/template}\n";
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(soy)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .typeRegistry(typeRegistry)
            .parse()
            .fileSet();
    assertTypes(soyTree);

    // Omitting optional args that match multiple inexact overloads remains ambiguous.
    assertResolveExpressionTypesFails(
        "Parameter types, 'int', do not uniquely satisfy one of the function signatures"
            + " ['int, string|undefined', 'int, int|undefined, bool|undefined'].",
        "{namespace ns}\n"
            + "{extern g: (a: int, b: string | undefined) => int}\n"
            + "  {jsimpl namespace=\"ns\" function=\"g\" /}\n"
            + "{/extern}\n"
            + "{extern g: (a: int, b: int | undefined, c: bool | undefined) => int}\n"
            + "  {jsimpl namespace=\"ns\" function=\"g\" /}\n"
            + "{/extern}\n"
            + "{template aaa}\n"
            + "  {g(1)}\n"
            + "{/template}\n");
  }

  @Test
  public void testAutoImplAssignmentInvalidatesTypeNarrowing() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {extern assignInIf: (p: string|undefined, other: string|undefined) => string}
                  {autoimpl}
                    {if $p == null}
                      {eval assertType('undefined', $p)}
                      {assign $p = $other /}
                      {eval assertType('string|undefined', $p)}
                      {if $p}
                        {eval assertType('string', $p)}
                        {return $p /}
                      {/if}
                    {/if}
                    {return '' /}
                  {/autoimpl}
                {/extern}

                {extern assignInvalidatesFieldNarrowing:
                    (r: [k: string|undefined], other: [k: string|undefined]) => string}
                  {autoimpl}
                    {if $r.k}
                      {eval assertType('string', $r.k)}
                      {assign $r = $other /}
                      {eval assertType('string|undefined', $r.k)}
                    {/if}
                    {return '' /}
                  {/autoimpl}
                {/extern}

                {extern assignInSwitch: (s: string|int|undefined, other: string|int|undefined) => int}
                  {autoimpl}
                    {switch $s}
                      {case 'a'}
                        {eval assertType('string', $s)}
                        {assign $s = $other /}
                        {eval assertType('int|string|undefined', $s)}
                        {return 1 /}
                      {default}
                        {return 0 /}
                    {/switch}
                  {/autoimpl}
                {/extern}

                {extern assignPreservesUnrelatedSubstitutions: (
                    p: string|undefined,
                    q: string|undefined,
                    r: string|undefined,
                    other: int) => string}
                  {autoimpl}
                    {if $p}
                      {if $q}
                        {if $r}
                          {assign $other = 1 /}
                          {eval assertType('string', $p)}
                          {eval assertType('string', $q)}
                          {eval assertType('string', $r)}
                          {assign $q = undefined /}
                          {eval assertType('string', $p)}
                          {eval assertType('string|undefined', $q)}
                          {eval assertType('string', $r)}
                          {assign $p = undefined /}
                          {eval assertType('string|undefined', $p)}
                          {eval assertType('string', $r)}
                        {/if}
                      {/if}
                    {/if}
                    {return '' /}
                  {/autoimpl}
                {/extern}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .typeRegistry(typeRegistry)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testAutoImplAssignmentInBranchInvalidatesOuterNarrowing() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {extern assignInNestedIf: (p: string|undefined, q: string|undefined, cond: bool) => string}
                  {autoimpl}
                    {if $p && $q}
                      {if $cond}
                        {assign $p = undefined /}
                      {else}
                        {eval assertType('string', $p)}
                      {/if}
                      {eval assertType('string|undefined', $p)}
                      {eval assertType('string', $q)}
                    {/if}
                    {return '' /}
                  {/autoimpl}
                {/extern}

                {extern assignInNestedSwitch: (p: string|undefined, q: string|undefined, n: int) => string}
                  {autoimpl}
                    {if $p && $q}
                      {switch $n}
                        {case 1}
                          {assign $p = undefined /}
                        {case 2}
                          {eval assertType('string', $p)}
                      {/switch}
                      {eval assertType('string|undefined', $p)}
                      {eval assertType('string', $q)}
                    {/if}
                    {return '' /}
                  {/autoimpl}
                {/extern}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .typeRegistry(typeRegistry)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testAutoImplAssignmentInLoopInvalidatesPreLoopNarrowing() {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(
                """
                {namespace ns}

                {extern assignInWhile: (p: string|undefined, q: string|undefined) => string}
                  {autoimpl}
                    {if $p && $q}
                      {while $p != null}
                        {eval assertType('string|undefined', $p)}
                        {eval assertType('string', $q)}
                        {if $p}
                          {eval assertType('string', $p)}
                          {assign $p = undefined /}
                          {eval assertType('string|undefined', $p)}
                        {/if}
                      {/while}
                      {eval assertType('string|undefined', $p)}
                      {eval assertType('string', $q)}
                    {/if}
                    {return '' /}
                  {/autoimpl}
                {/extern}

                {extern assignInFor:
                    (p: string|undefined, items: list<string>|undefined) => string}
                  {autoimpl}
                    {if $p && $items}
                      {for $item in $items}
                        {eval assertType('string|undefined', $p)}
                        {assign $p = undefined /}
                      {/for}
                      {eval assertType('string|undefined', $p)}
                    {/if}
                    {return '' /}
                  {/autoimpl}
                {/extern}
                """)
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .typeRegistry(typeRegistry)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  @Test
  public void testAutoImplAssignmentPreventsStaleMethodCall() {
    assertResolveExpressionTypesFails(
        "Method 'substring' does not exist on type 'int|string'.",
        """
        {namespace ns}
        {extern staleNarrow: (p: string|int) => string}
          {autoimpl}
            {if $p instanceof string}
              {assign $p = 1 /}
              {eval $p.substring(0)}
            {/if}
            {return '' /}
          {/autoimpl}
        {/extern}
        """);

    // Reassignment in a {while} body also invalidates pre-loop narrowing for the {while} condition.
    assertResolveExpressionTypesFails(
        "Method 'substring' does not exist on type 'int|string'.",
        """
        {namespace ns}
        {extern staleWhileCondition: (p: string|int) => string}
          {autoimpl}
            {if $p instanceof string}
              {while $p.substring(0) != ''}
                {assign $p = 1 /}
              {/while}
            {/if}
            {return '' /}
          {/autoimpl}
        {/extern}
        """);
  }

  private void assertTypes(String... lines) {
    SoyFileSetNode soyTree =
        SoyFileSetParserBuilder.forFileContents(constructFileSource(lines))
            .addSoyFunction(ASSERT_TYPE_FUNCTION)
            .typeRegistry(typeRegistry)
            .parse()
            .fileSet();
    assertTypes(soyTree);
  }

  /** Traverses the tree and checks all the calls to {@code assertType} */
  private void assertTypes(SoyNode node) {
    var i = SoyTreeUtils.allFunctionInvocations(node, ASSERT_TYPE_FUNCTION).iterator();
    if (!i.hasNext()) {
      throw new AssertionError();
    }
    i.forEachRemaining(
        fn -> {
          StringNode expected = (StringNode) fn.getChild(0);
          SoyType actualType = fn.getChild(1).getType();
          assertWithMessage("assertion @ %s", fn.getSourceLocation())
              .that(actualType.toString())
              .isEqualTo(expected.getValue());
        });
  }
}
