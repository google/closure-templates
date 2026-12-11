/*
 * Copyright 2017 Google Inc.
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
import static com.google.template.soy.jbcsrc.TemplateTester.getDefaultContext;

import com.google.common.base.Joiner;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Iterables;
import com.google.protobuf.Descriptors.GenericDescriptor;
import com.google.template.soy.data.LoggingAdvisingAppendable;
import com.google.template.soy.data.LoggingAdvisingAppendable.BufferingAppendable;
import com.google.template.soy.data.SoyDataException;
import com.google.template.soy.data.SoyValueConverter;
import com.google.template.soy.data.SoyValueProvider;
import com.google.template.soy.data.internal.ParamStore;
import com.google.template.soy.data.restricted.UndefinedData;
import com.google.template.soy.jbcsrc.TemplateTester.CompiledTemplateSubject;
import com.google.template.soy.jbcsrc.api.RenderResult;
import com.google.template.soy.jbcsrc.runtime.JbcSrcRuntime;
import com.google.template.soy.jbcsrc.shared.CompiledTemplate;
import com.google.template.soy.jbcsrc.shared.CompiledTemplates;
import com.google.template.soy.jbcsrc.shared.SaveStateMetaFactory;
import com.google.template.soy.jbcsrc.shared.StackFrame;
import com.google.template.soy.testing.Example;
import com.google.template.soy.testing.ExampleExtendable;
import com.google.template.soy.testing.Foo;
import com.google.template.soy.testing.KvPair;
import com.google.template.soy.testing.ProtoMap;
import com.google.template.soy.testing.ProtoMap.InnerMessage;
import com.google.template.soy.testing.Repeated;
import com.google.template.soy.testing.SomeEmbeddedMessage;
import com.google.template.soy.testing.SomeEnum;
import com.google.template.soy.testing.SomeExtension;
import com.google.template.soy.testing.SoyFileSetParserBuilder;
import com.google.template.soy.testing3.Proto3Message;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Tests for {@code jbcsrc's} support for protocol buffers. Extracted into a separate test case to
 * make it easier to exclude from the open source build.
 */
@RunWith(JUnit4.class)
public final class ProtoSupportTest {
  private static final Joiner JOINER = Joiner.on('\n');

  private static final String STACK_FRAME_INTERNAL_NAME = Type.getInternalName(StackFrame.class);
  private static final String SAVE_STATE_META_FACTORY_INTERNAL_NAME =
      Type.getInternalName(SaveStateMetaFactory.class);
  private static final String JBCSRC_RUNTIME_INTERNAL_NAME =
      Type.getInternalName(JbcSrcRuntime.class);
  private static final String RENDER_RESULT_INTERNAL_NAME =
      Type.getInternalName(RenderResult.class);
  private static final String SOY_VALUE_PROVIDER_INTERNAL_NAME =
      Type.getInternalName(SoyValueProvider.class);

  private static final GenericDescriptor[] descriptors = {
    Example.getDescriptor(),
    ExampleExtendable.getDescriptor(),
    Foo.getDescriptor(),
    KvPair.getDescriptor(),
    ProtoMap.getDescriptor(),
    Repeated.getDescriptor(),
    SomeEmbeddedMessage.getDescriptor(),
    SomeEnum.getDescriptor(),
    SomeExtension.getDescriptor(),
    Proto3Message.getDescriptor(),
    Example.someBoolExtension.getDescriptor(),
    Example.someIntExtension.getDescriptor(),
    Example.listExtension.getDescriptor()
  };

  @Test
  public void testSimpleProto() {
    assertThatTemplateBody(
            "{@param proto : KvPair}",
            "{$proto.getKeyOrUndefined()}{\\n}",
            "{$proto.getValueOrUndefined()}{\\n}",
            "{$proto.getAnotherValueOrUndefined()}")
        .rendersAs(
            "key\nvalue\n3",
            ImmutableMap.of(
                "proto",
                KvPair.newBuilder().setKey("key").setValue("value").setAnotherValue(3).build()));
  }

  @Test
  public void testTypedConstant_protoToMessage() {
    assertThatFileContent(
            "{const M: Message = ExampleExtendable(someString: 'a') /}",
            "{template foo}{M == M}{/template}")
        .rendersAs("true");
  }

  @Test
  public void testTypedConstant_boxedProtoToMessage() {
    assertThatFileContent(
            "{const FLAG = true /}",
            "{const M: Message = FLAG ? ExampleExtendable(someString: 'a') : KvPair() /}",
            "{template foo}{M == M}{/template}")
        .rendersAs("true");
  }

  @Test
  public void testProtoInitRepeatedFieldInExternAutoimplAfterIf() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern createExample: (l: list<int>) => ExampleExtendable}",
            "  {autoimpl}",
            "    {if $l.length == 0}",
            "      {return ExampleExtendable() /}",
            "    {/if}",
            "    {return ExampleExtendable(",
            "        repeatedLongWithInt52JsTypeList: [$item + 1 for $item in $l]",
            "    ) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param l: list<int>}",
            "  {let $p: createExample($l) /}",
            "  {$p.getRepeatedLongWithInt52JsTypeList()[0]}{\\n}",
            "  {$p.getRepeatedLongWithInt52JsTypeList()[1]}",
            "{/template}");
    tester.rendersAs(
        JOINER.join("1001", "2001"), ImmutableMap.of("l", ImmutableList.of(1000, 2000)));
    tester.rendersAs(
        JOINER.join("undefined", "undefined"), ImmutableMap.of("l", ImmutableList.of()));
    assertAutoImplHasNoDetaches(tester, "createExample");
  }

  @Test
  public void testProtoInitRepeatedFieldInExternAutoimplInIfCondition() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern pickList: (a: list<int>, b: list<int>) => ExampleExtendable}",
            "  {autoimpl}",
            "    {if ExampleExtendable(repeatedLongWithInt52JsTypeList: $a)"
                + ".getRepeatedLongWithInt52JsTypeList().length > 0}",
            "      {return ExampleExtendable(repeatedLongWithInt52JsTypeList: $a) /}",
            "    {elseif ExampleExtendable(repeatedLongWithInt52JsTypeList: $b)"
                + ".getRepeatedLongWithInt52JsTypeList().length > 0}",
            "      {return ExampleExtendable(repeatedLongWithInt52JsTypeList: $b) /}",
            "    {else}",
            "      {return ExampleExtendable() /}",
            "    {/if}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param a: list<int>}",
            "  {@param b: list<int>}",
            "  {let $p: pickList($a, $b) /}",
            "  {$p.getRepeatedLongWithInt52JsTypeList()}",
            "{/template}");
    tester.rendersAs("1,2", ImmutableMap.of("a", ImmutableList.of(1, 2), "b", ImmutableList.of(3)));
    tester.rendersAs("3,4", ImmutableMap.of("a", ImmutableList.of(), "b", ImmutableList.of(3, 4)));
    tester.rendersAs("", ImmutableMap.of("a", ImmutableList.of(), "b", ImmutableList.of()));
    assertAutoImplHasNoDetaches(tester, "pickList");
  }

  @Test
  public void testProtoInitRepeatedFieldInExternAutoimplAfterNonLiteralSwitch() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern createExample: (x: int, y: int, l: list<int>) => ExampleExtendable}",
            "  {autoimpl}",
            "    {switch $x}",
            "      {case $y,"
                + " ExampleExtendable(repeatedLongWithInt52JsTypeList: $l)"
                + ".getRepeatedLongWithInt52JsTypeList().length}",
            "        {return ExampleExtendable(repeatedLongWithInt52JsTypeList: $l) /}",
            "    {/switch}",
            "    {return ExampleExtendable(",
            "        repeatedLongWithInt52JsTypeList: [$item + 10 for $item in $l]",
            "    ) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param x: int}",
            "  {@param y: int}",
            "  {@param l: list<int>}",
            "  {let $p: createExample($x, $y, $l) /}",
            "  {$p.getRepeatedLongWithInt52JsTypeList()}",
            "{/template}");
    tester.rendersAs("5,6", ImmutableMap.of("x", 99, "y", 99, "l", ImmutableList.of(5, 6)));
    tester.rendersAs("5,6", ImmutableMap.of("x", 2, "y", 99, "l", ImmutableList.of(5, 6)));
    tester.rendersAs("15,16", ImmutableMap.of("x", 0, "y", 99, "l", ImmutableList.of(5, 6)));
    assertAutoImplHasNoDetaches(tester, "createExample");
  }

  @Test
  public void testProtoInitMapFieldInExternAutoimplAfterIfAndEval() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern createProtoMap: (includeExtra: bool, value: string) => ProtoMap}",
            "  {autoimpl}",
            "    {let $m: map() as mutable_map<string, string> /}",
            "    {eval $m.set('a', $value)}",
            "    {if $includeExtra}",
            "      {eval $m.set('b', $value + '!')}",
            "    {/if}",
            "    {return ProtoMap(mapFieldMap: $m) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param includeExtra: bool}",
            "  {@param value: string}",
            "  {let $p: createProtoMap($includeExtra, $value) /}",
            "  {$p.getMapFieldMap().get('a')}:{$p.getMapFieldMap().get('b') ?? 'none'}",
            "{/template}");
    tester.rendersAs("hi:hi!", ImmutableMap.of("includeExtra", true, "value", "hi"));
    tester.rendersAs("hi:none", ImmutableMap.of("includeExtra", false, "value", "hi"));
    assertAutoImplHasNoDetaches(tester, "createProtoMap");
  }

  @Test
  public void testProtoInitRepeatedFieldFromPushedMutableListInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern createExample: (l: list<int>) => ExampleExtendable}",
            "  {autoimpl}",
            "    {let $items: [] as mutable_list<int> /}",
            "    {for $item in $l}",
            "      {eval $items.push($item + 1)}",
            "    {/for}",
            "    {return ExampleExtendable(repeatedLongWithInt52JsTypeList: $items) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param l: list<int>}",
            "  {let $p: createExample($l) /}",
            "  {$p.getRepeatedLongWithInt52JsTypeList().length}"
                + ":{$p.getRepeatedLongWithInt52JsTypeList()}",
            "{/template}");
    tester.rendersAs("2:1001,2001", ImmutableMap.of("l", ImmutableList.of(1000, 2000)));
    tester.rendersAs("0:", ImmutableMap.of("l", ImmutableList.of()));
  }

  @Test
  public void testProtoInitRepeatedMessageFieldFromMutableListInIfInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern createExample: (keys: list<string>) => ExampleExtendable}",
            "  {autoimpl}",
            "    {let $items: [] as mutable_list<SomeEmbeddedMessage> /}",
            "    {if $keys.length > 0}",
            "      {let $strs: [$k + '!' for $k in $keys] /}",
            "      {eval $items.push(SomeEmbeddedMessage(someEmbeddedRepeatedStringList: $strs))}",
            "    {/if}",
            "    {return ExampleExtendable(repeatedEmbeddedMessageList: $items) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param keys: list<string>}",
            "  {let $p: createExample($keys) /}",
            "  {$p.getRepeatedEmbeddedMessageList().length}{\\n}",
            "  {for $m in $p.getRepeatedEmbeddedMessageList()}",
            "    {$m.getSomeEmbeddedRepeatedStringList()}",
            "  {/for}",
            "{/template}");
    tester.rendersAs(
        JOINER.join("1", "a!,b!"), ImmutableMap.of("keys", ImmutableList.of("a", "b")));
    tester.rendersAs("0\n", ImmutableMap.of("keys", ImmutableList.of()));
  }

  @Test
  public void testProtoInitRepeatedFieldFromUncastMutableListInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern createExample: (l: list<int>) => ExampleExtendable}",
            "  {autoimpl}",
            "    {let $items: [] /}",
            "    {for $item in $l}",
            "      {eval $items.push($item + 1)}",
            "    {/for}",
            "    {return ExampleExtendable(repeatedLongWithInt52JsTypeList: $items) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param l: list<int>}",
            "  {let $p: createExample($l) /}",
            "  {$p.getRepeatedLongWithInt52JsTypeList().length}"
                + ":{$p.getRepeatedLongWithInt52JsTypeList()}",
            "{/template}");
    tester.rendersAs("2:1001,2001", ImmutableMap.of("l", ImmutableList.of(1000, 2000)));
    tester.rendersAs("0:", ImmutableMap.of("l", ImmutableList.of()));
  }

  @Test
  public void testProtoInitRepeatedExtensionFromPushedMutableListInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern createExample: (l: list<int>) => ExampleExtendable}",
            "  {autoimpl}",
            "    {let $items: [] as mutable_list<int> /}",
            "    {for $item in $l}",
            "      {eval $items.push($item + 1)}",
            "    {/for}",
            "    {return ExampleExtendable(listExtensionList: $items) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param l: list<int>}",
            "  {let $p: createExample($l) /}",
            "  {$p.getExtension(listExtensionList).length}"
                + ":{$p.getExtension(listExtensionList)}",
            "{/template}");
    tester.rendersAs("2:1001,2001", ImmutableMap.of("l", ImmutableList.of(1000, 2000)));
    tester.rendersAs("0:", ImmutableMap.of("l", ImmutableList.of()));
  }

  @Test
  public void testProtoInitMapFieldFromReassignedEmptyMapInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{const EMPTY_MAP = map() /}",
            "{export extern createProtoMap:"
                + " (useParam: bool, paramMap: map<string, string>) => ProtoMap}",
            "  {autoimpl}",
            "    {let $m: EMPTY_MAP as map<string, string> /}",
            "    {if $useParam}",
            "      {assign $m = $paramMap /}",
            "    {/if}",
            "    {return ProtoMap(mapFieldMap: $m) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param useParam: bool}",
            "  {@param paramMap: map<string, string>}",
            "  {let $p: createProtoMap($useParam, $paramMap) /}",
            "  {$p.getMapFieldMap().get('k') ?? 'empty'}",
            "{/template}");
    tester.rendersAs("v", ImmutableMap.of("useParam", true, "paramMap", ImmutableMap.of("k", "v")));
    tester.rendersAs(
        "empty", ImmutableMap.of("useParam", false, "paramMap", ImmutableMap.of("k", "v")));
  }

  @Test
  public void testProtoInitMapFieldFromMutableAndImmutableMapUnionInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern createProtoMap:"
                + " (useMutable: bool, paramMap: map<string, string>) => ProtoMap}",
            "  {autoimpl}",
            "    {let $m: map() /}",
            "    {eval $m.set('k', 'fromMutable')}",
            "    {return ProtoMap(mapFieldMap: $useMutable ? $m : $paramMap) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param useMutable: bool}",
            "  {@param paramMap: map<string, string>}",
            "  {let $p: createProtoMap($useMutable, $paramMap) /}",
            "  {$p.getMapFieldMap().get('k') ?? 'empty'}",
            "{/template}");
    tester.rendersAs(
        "fromMutable",
        ImmutableMap.of("useMutable", true, "paramMap", ImmutableMap.of("k", "fromParam")));
    tester.rendersAs(
        "fromParam",
        ImmutableMap.of("useMutable", false, "paramMap", ImmutableMap.of("k", "fromParam")));
    tester.rendersAs("empty", ImmutableMap.of("useMutable", false, "paramMap", ImmutableMap.of()));
  }

  @Test
  public void testProtoInitMapFieldFromUnknownMapInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern createFromUnknown: (m: ?) => ProtoMap}",
            "  {autoimpl}",
            "    {return ProtoMap(mapFieldMap: $m) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param m: ?}",
            "  {let $p: createFromUnknown($m) /}",
            "  {$p.getMapFieldMap().get('k') ?? 'empty'}",
            "{/template}");
    tester.rendersAs("v1", ImmutableMap.of("m", ImmutableMap.of("k", "v1")));
    tester.rendersAs("empty", ImmutableMap.of("m", UndefinedData.INSTANCE));
  }

  @Test
  public void testProtoInitMapFieldFromUnboxedValueCastToUnknownFailsAtRuntime() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{template foo}",
            "  {@param useList: bool}",
            "  {let $p: $useList",
            "      ? ProtoMap(mapFieldMap: [] as ?)",
            "      : ProtoMap(mapFieldMap: 'notAMap' as ?) /}",
            "  {$p.getMapFieldMap().get('k') ?? 'empty'}",
            "{/template}");
    tester.failsToRenderWith(SoyDataException.class, ImmutableMap.of("useList", true));
    tester.failsToRenderWith(SoyDataException.class, ImmutableMap.of("useList", false));
  }

  @Test
  public void testProtoInitRepeatedStringAndBytesFieldsFromMutableListsInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern buildRepeated: () => Repeated}",
            "  {autoimpl}",
            "    {let $strs: [] /}",
            "    {eval $strs.push('a', 'b')}",
            "    {let $bytes: [] as mutable_list<string> /}",
            "    {eval $bytes.push('ABCD', 'AQID')}",
            "    {return Repeated(stringFieldList: $strs, bytesFieldList: $bytes) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {let $rep: buildRepeated() /}",
            "  {$rep.getStringFieldList()}{\\n}",
            "  {$rep.getBytesFieldList()}",
            "{/template}");
    tester.rendersAs(JOINER.join("a,b", "ABCD,AQID"));
  }

  @Test
  public void testProtoInitRepeatedClosedEnumFieldFromMutableListInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern buildClosedEnum: () => Foo}",
            "  {autoimpl}",
            "    {let $enums: [] /}",
            "    {eval $enums.push(Foo.InnerEnum.ONE, Foo.InnerEnum.TWO)}",
            "    {return Foo(someRepeatedEnumList: $enums) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {buildClosedEnum().getSomeRepeatedEnumList()}",
            "{/template}");
    tester.rendersAs("1,2");
  }

  @Test
  public void testProtoInitRepeatedOpenEnumFieldFromMutableListInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern buildOpenEnum: () => Proto3Message}",
            "  {autoimpl}",
            "    {let $enums: [] as mutable_list<Proto3Message.AnEnum> /}",
            "    {eval $enums.push(Proto3Message.AnEnum.ONE, Proto3Message.AnEnum.TWO)}",
            "    {return Proto3Message(anEnumsList: $enums) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {buildOpenEnum().getAnEnumsList()}",
            "{/template}");
    tester.rendersAs("1,2");
  }

  @Test
  public void testProtoInitRepeatedFieldFromReassignedEmptyListInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{const EMPTY_LIST = [] /}",
            "{export extern createExample:"
                + " (useParam: bool, paramList: list<int>) => ExampleExtendable}",
            "  {autoimpl}",
            "    {let $l: EMPTY_LIST as list<int> /}",
            "    {if $useParam}",
            "      {assign $l = $paramList /}",
            "    {/if}",
            "    {return ExampleExtendable(repeatedLongWithInt52JsTypeList: $l) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param useParam: bool}",
            "  {@param paramList: list<int>}",
            "  {let $p: createExample($useParam, $paramList) /}",
            "  {$p.getRepeatedLongWithInt52JsTypeList().length}"
                + ":{$p.getRepeatedLongWithInt52JsTypeList()}",
            "{/template}");
    tester.rendersAs(
        "2:10,20", ImmutableMap.of("useParam", true, "paramList", ImmutableList.of(10, 20)));
    tester.rendersAs(
        "0:", ImmutableMap.of("useParam", false, "paramList", ImmutableList.of(10, 20)));
  }

  @Test
  public void testProtoInitMessageMapFieldFromMutableAndImmutableMapUnionInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern createProtoMap:"
                + " (useMutable: bool, paramMap: map<int, ProtoMap.InnerMessage>) => ProtoMap}",
            "  {autoimpl}",
            "    {let $m: map() /}",
            "    {eval $m.set(1, ProtoMap.InnerMessage(field: 42))}",
            "    {return ProtoMap(mapMessageFieldMap: $useMutable ? $m : $paramMap) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param useMutable: bool}",
            "  {@param paramMap: map<int, ProtoMap.InnerMessage>}",
            "  {let $p: createProtoMap($useMutable, $paramMap) /}",
            "  {$p.getMapMessageFieldMap().get(1)?.getFieldOrUndefined() ?? 'empty'}",
            "{/template}");
    tester.rendersAs(
        "42",
        ImmutableMap.of(
            "useMutable",
            true,
            "paramMap",
            SoyValueConverter.markAsSoyMap(
                ImmutableMap.of(1, InnerMessage.newBuilder().setField(7).build()))));
    tester.rendersAs(
        "7",
        ImmutableMap.of(
            "useMutable",
            false,
            "paramMap",
            SoyValueConverter.markAsSoyMap(
                ImmutableMap.of(1, InnerMessage.newBuilder().setField(7).build()))));
    tester.rendersAs(
        "empty",
        ImmutableMap.of(
            "useMutable", false, "paramMap", SoyValueConverter.markAsSoyMap(ImmutableMap.of())));
  }

  @Test
  public void testProtoInitMapFieldFromMapOfPushedUncastMutableListInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{export extern createProtoMap:"
                + " (include: bool, key: string, value: string) => ProtoMap}",
            "  {autoimpl}",
            "    {let $entries: [] /}",
            "    {if $include}",
            "      {eval $entries.push(record(key: $key, value: $value))}",
            "    {/if}",
            "    {return ProtoMap(mapFieldMap: map($entries)) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param include: bool}",
            "  {@param key: string}",
            "  {@param value: string}",
            "  {let $p: createProtoMap($include, $key, $value) /}",
            "  {$p.getMapFieldMap().get($key) ?? 'empty'}",
            "{/template}");
    tester.rendersAs("v", ImmutableMap.of("include", true, "key", "k", "value", "v"));
    tester.rendersAs("empty", ImmutableMap.of("include", false, "key", "k", "value", "v"));
  }

  @Test
  public void
      testProtoInitRepeatedFieldFromEmptyListTernaryWithUncastMutableListInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{const EMPTY_LIST = [] /}",
            "{export extern createExample: (useEmpty: bool, value: int) => ExampleExtendable}",
            "  {autoimpl}",
            "    {let $items: [] /}",
            "    {eval $items.push($value)}",
            "    {return ExampleExtendable("
                + "repeatedLongWithInt52JsTypeList: $useEmpty ? EMPTY_LIST : $items) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param useEmpty: bool}",
            "  {@param value: int}",
            "  {let $p: createExample($useEmpty, $value) /}",
            "  {$p.getRepeatedLongWithInt52JsTypeList().length}"
                + ":{$p.getRepeatedLongWithInt52JsTypeList()}",
            "{/template}");
    tester.rendersAs("1:42", ImmutableMap.of("useEmpty", false, "value", 42));
    tester.rendersAs("0:", ImmutableMap.of("useEmpty", true, "value", 42));
  }

  @Test
  public void testProtoInitRepeatedFieldFromEmptyListReassignedUncastMutableListInExternAutoimpl() {
    CompiledTemplateSubject tester =
        assertThatFileContent(
            "{const EMPTY_LIST = [] /}",
            "{export extern createExample: (useMutable: bool, value: int) => ExampleExtendable}",
            "  {autoimpl}",
            "    {let $items: [] /}",
            "    {eval $items.push($value)}",
            "    {let $x: EMPTY_LIST /}",
            "    {if $useMutable}",
            "      {assign $x = $items /}",
            "    {/if}",
            "    {return ExampleExtendable(repeatedLongWithInt52JsTypeList: $x) /}",
            "  {/autoimpl}",
            "{/extern}",
            "{template foo}",
            "  {@param useMutable: bool}",
            "  {@param value: int}",
            "  {let $p: createExample($useMutable, $value) /}",
            "  {$p.getRepeatedLongWithInt52JsTypeList().length}"
                + ":{$p.getRepeatedLongWithInt52JsTypeList()}",
            "{/template}");
    tester.rendersAs("1:42", ImmutableMap.of("useMutable", true, "value", 42));
    tester.rendersAs("0:", ImmutableMap.of("useMutable", false, "value", 42));
  }

  private static void assertAutoImplHasNoDetaches(
      CompiledTemplateSubject subject, String methodName) {
    int[] matchCount = {0};
    List<String> violations = new ArrayList<>();
    ClassVisitor visitor =
        new ClassVisitor(Opcodes.ASM9) {
          @Override
          public MethodVisitor visitMethod(
              int access, String name, String descriptor, String signature, String[] exceptions) {
            if (!methodName.equals(name)) {
              return null;
            }
            matchCount[0]++;
            if (descriptor.contains(STACK_FRAME_INTERNAL_NAME)) {
              violations.add("methodDescriptor " + name + descriptor);
            }
            return new MethodVisitor(Opcodes.ASM9) {
              @Override
              public void visitMethodInsn(
                  int opcode,
                  String owner,
                  String insnName,
                  String insnDescriptor,
                  boolean isInterface) {
                if (owner.contains(STACK_FRAME_INTERNAL_NAME)
                    || insnDescriptor.contains(STACK_FRAME_INTERNAL_NAME)
                    || (owner.equals(JBCSRC_RUNTIME_INTERNAL_NAME)
                        && (insnName.equals("getListStatus") || insnName.equals("getMapStatus")))
                    || (owner.equals(RENDER_RESULT_INTERNAL_NAME) && insnName.equals("isDone"))
                    || (owner.equals(SOY_VALUE_PROVIDER_INTERNAL_NAME)
                        && insnName.equals("status"))) {
                  violations.add("method " + owner + "." + insnName + insnDescriptor);
                }
              }

              @Override
              public void visitInvokeDynamicInsn(
                  String insnName,
                  String insnDescriptor,
                  Handle bootstrapMethodHandle,
                  Object... bootstrapMethodArguments) {
                if (bootstrapMethodHandle.getOwner().equals(SAVE_STATE_META_FACTORY_INTERNAL_NAME)
                    || insnDescriptor.contains(STACK_FRAME_INTERNAL_NAME)) {
                  violations.add(
                      "invokedynamic "
                          + insnName
                          + insnDescriptor
                          + " via "
                          + bootstrapMethodHandle.getOwner()
                          + "."
                          + bootstrapMethodHandle.getName());
                }
              }

              @Override
              public void visitTypeInsn(int opcode, String type) {
                if (type.contains(STACK_FRAME_INTERNAL_NAME)) {
                  violations.add("type " + type);
                }
              }

              @Override
              public void visitFieldInsn(
                  int opcode, String owner, String insnName, String insnDescriptor) {
                if (owner.contains(STACK_FRAME_INTERNAL_NAME)
                    || insnDescriptor.contains(STACK_FRAME_INTERNAL_NAME)) {
                  violations.add("field " + owner + "." + insnName + ":" + insnDescriptor);
                }
              }
            };
          }
        };
    for (byte[] classBytes : subject.compiledClassBytes()) {
      new ClassReader(classBytes).accept(visitor, /* parsingOptions= */ 0);
    }
    assertWithMessage("expected exactly one compiled method named %s", methodName)
        .that(matchCount[0])
        .isEqualTo(1);
    assertWithMessage("unexpected detach bytecode in %s", methodName).that(violations).isEmpty();
  }

  private CompiledTemplateSubject assertThatTemplateBody(String... body) {
    return assertThatFileContent(JOINER.join("{template foo}", JOINER.join(body), "{/template}"));
  }

  private CompiledTemplateSubject assertThatFileContent(String... content) {
    try {
      SoyFileSetParserBuilder builder =
          SoyFileSetParserBuilder.forTemplateAndImports(JOINER.join(content), descriptors);
      return TemplateTester.assertThatFile(
              Iterables.getOnlyElement(builder.build().soyFileSuppliers().values())
                  .asCharSource()
                  .read())
          .withTypeRegistry(builder.getTypeRegistry());
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
  }

  private String render(CompiledTemplates templates, String name, ParamStore params) {
    CompiledTemplate caller = templates.getTemplate(name);
    BufferingAppendable sb = LoggingAdvisingAppendable.buffering();
    try {
      assertThat(caller.render(null, params, sb, getDefaultContext(templates))).isNull();
    } catch (IOException e) {
      throw new RuntimeException(e);
    }
    return sb.toString();
  }
}
