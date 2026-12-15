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

package com.google.template.soy.jbcsrc.shared;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.Message;
import com.google.template.soy.data.SoyDataException;
import com.google.template.soy.data.SoyList;
import com.google.template.soy.data.SoyProtoValue;
import com.google.template.soy.data.SoySet;
import com.google.template.soy.data.SoyValue;
import com.google.template.soy.data.SoyValueProvider;
import com.google.template.soy.data.internal.ListImpl;
import com.google.template.soy.data.internal.SetImpl;
import com.google.template.soy.data.restricted.BooleanData;
import com.google.template.soy.data.restricted.FloatData;
import com.google.template.soy.data.restricted.IntegerData;
import com.google.template.soy.data.restricted.NullData;
import com.google.template.soy.data.restricted.StringData;
import com.google.template.soy.data.restricted.UndefinedData;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class JbcSrcFunctionValueTest {

  @SuppressWarnings("unused") // Invoked reflectively via MethodHandles.lookup().findStatic().
  private static String acceptBoxed(SoyValue a, SoyValue b) {
    return a.coerceToString() + ":" + b.coerceToString();
  }

  @SuppressWarnings("unused") // Invoked reflectively via MethodHandles.lookup().findStatic().
  private static String acceptUnboxed(String s, long n, boolean b, double d) {
    return s + ":" + n + ":" + b + ":" + d;
  }

  @SuppressWarnings("unused") // Invoked reflectively via MethodHandles.lookup().findStatic().
  private static double acceptDouble(double d) {
    return d * 2.0;
  }

  @SuppressWarnings("unused") // Invoked reflectively via MethodHandles.lookup().findStatic().
  private static long acceptLong(long n) {
    return n + 1;
  }

  @SuppressWarnings("unused") // Invoked reflectively via MethodHandles.lookup().findStatic().
  private static long noArgs() {
    return 42L;
  }

  @SuppressWarnings("unused") // Invoked reflectively via MethodHandles.lookup().findStatic().
  private static String withRenderContextTarget(RenderContext unused, SoyValue a, SoyValue b) {
    return a.coerceToString() + "|" + b.coerceToString();
  }

  @Test
  public void adaptExternValue_toSoyValue() {
    assertThat(JbcSrcFunctionValue.adaptExternValue("hi", SoyValue.class))
        .isEqualTo(StringData.forValue("hi"));
    assertThat(JbcSrcFunctionValue.adaptExternValue(7L, SoyValue.class))
        .isEqualTo(IntegerData.forValue(7L));
    assertThat(JbcSrcFunctionValue.adaptExternValue(2.5d, SoyValue.class))
        .isEqualTo(FloatData.forValue(2.5d));
    assertThat(JbcSrcFunctionValue.adaptExternValue(true, SoyValue.class))
        .isEqualTo(BooleanData.TRUE);
    assertThat(JbcSrcFunctionValue.adaptExternValue(null, SoyValue.class))
        .isEqualTo(NullData.INSTANCE);
    assertThat(JbcSrcFunctionValue.adaptExternValue(UndefinedData.INSTANCE, SoyValue.class))
        .isSameInstanceAs(UndefinedData.INSTANCE);

    FileDescriptorProto proto = FileDescriptorProto.newBuilder().setName("a.proto").build();
    Object boxedProto = JbcSrcFunctionValue.adaptExternValue(proto, SoyValue.class);
    assertThat(boxedProto).isInstanceOf(SoyProtoValue.class);
    assertThat(((SoyProtoValue) boxedProto).getProto()).isEqualTo(proto);

    ImmutableList<SoyValueProvider> list = ImmutableList.of(StringData.forValue("x"));
    Object boxedList = JbcSrcFunctionValue.adaptExternValue(list, SoyValue.class);
    assertThat(boxedList).isInstanceOf(SoyList.class);
    assertThat(((SoyList) boxedList).asJavaList()).containsExactly(StringData.forValue("x"));

    ImmutableSet<SoyValueProvider> set = ImmutableSet.of(StringData.forValue("y"));
    Object boxedSet = JbcSrcFunctionValue.adaptExternValue(set, SoyValue.class);
    assertThat(boxedSet).isInstanceOf(SoySet.class);
    assertThat(((SoySet) boxedSet).contains(StringData.forValue("y"))).isTrue();
  }

  @Test
  public void adaptExternValue_fromSoyValueToUnboxed() {
    assertThat(JbcSrcFunctionValue.adaptExternValue(StringData.forValue("hi"), String.class))
        .isEqualTo("hi");
    assertThat(JbcSrcFunctionValue.adaptExternValue(BooleanData.TRUE, boolean.class))
        .isEqualTo(true);
    assertThat(JbcSrcFunctionValue.adaptExternValue(IntegerData.forValue(9L), long.class))
        .isEqualTo(9L);
    assertThat(JbcSrcFunctionValue.adaptExternValue(FloatData.forValue(5.0d), long.class))
        .isEqualTo(5L);
    assertThat(JbcSrcFunctionValue.adaptExternValue(IntegerData.forValue(9L), double.class))
        .isEqualTo(9.0d);
    assertThat(JbcSrcFunctionValue.adaptExternValue(FloatData.forValue(3.5d), double.class))
        .isEqualTo(3.5d);

    FileDescriptorProto proto = FileDescriptorProto.newBuilder().setName("b.proto").build();
    assertThat(JbcSrcFunctionValue.adaptExternValue(SoyProtoValue.create(proto), Message.class))
        .isEqualTo(proto);
    assertThat(
            JbcSrcFunctionValue.adaptExternValue(
                SoyProtoValue.create(proto), FileDescriptorProto.class))
        .isEqualTo(proto);

    SoyList soyList = ListImpl.forProviderList(ImmutableList.of(StringData.forValue("a")));
    assertThat(JbcSrcFunctionValue.adaptExternValue(soyList, List.class))
        .isEqualTo(ImmutableList.of(StringData.forValue("a")));
  }

  @Test
  public void adaptExternValue_nullishSoyValueToUnboxed() {
    assertThat(JbcSrcFunctionValue.adaptExternValue(NullData.INSTANCE, String.class)).isNull();
    assertThat(JbcSrcFunctionValue.adaptExternValue(UndefinedData.INSTANCE, String.class)).isNull();
    assertThat(JbcSrcFunctionValue.adaptExternValue(NullData.INSTANCE, Message.class)).isNull();
    assertThat(JbcSrcFunctionValue.adaptExternValue(NullData.INSTANCE, List.class)).isNull();

    assertThrows(
        SoyDataException.class,
        () -> JbcSrcFunctionValue.adaptExternValue(NullData.INSTANCE, long.class));
    assertThrows(
        SoyDataException.class,
        () -> JbcSrcFunctionValue.adaptExternValue(UndefinedData.INSTANCE, boolean.class));
    assertThrows(
        SoyDataException.class,
        () -> JbcSrcFunctionValue.adaptExternValue(NullData.INSTANCE, double.class));
  }

  @Test
  public void adaptExternValue_numericConversions() {
    assertThat(JbcSrcFunctionValue.adaptExternValue(5L, double.class)).isEqualTo(5.0d);
    assertThat(JbcSrcFunctionValue.adaptExternValue(5.0d, long.class)).isEqualTo(5L);
    assertThrows(
        IllegalArgumentException.class,
        () -> JbcSrcFunctionValue.adaptExternValue(1e20d, long.class));
    assertThat(JbcSrcFunctionValue.adaptExternValue("plain", String.class)).isEqualTo("plain");
  }

  @Test
  public void callAndBind_adaptMismatchedArgumentTypes() throws Throwable {
    MethodHandles.Lookup lookup = MethodHandles.lookup();

    MethodHandle boxedHandle =
        lookup.findStatic(
            JbcSrcFunctionValueTest.class,
            "acceptBoxed",
            MethodType.methodType(String.class, SoyValue.class, SoyValue.class));
    JbcSrcFunctionValue boxedFn = JbcSrcFunctionValue.create(boxedHandle);
    assertThat(boxedFn.call(ImmutableList.of("hello", 42L))).isEqualTo("hello:42");
    assertThat(boxedFn.call(ImmutableList.of("onlyFirst"))).isEqualTo("onlyFirst:undefined");
    assertThat(boxedFn.bind(ImmutableList.of("bound")).call(ImmutableList.of(true)))
        .isEqualTo("bound:true");

    MethodHandle unboxedHandle =
        lookup.findStatic(
            JbcSrcFunctionValueTest.class,
            "acceptUnboxed",
            MethodType.methodType(
                String.class, String.class, long.class, boolean.class, double.class));
    JbcSrcFunctionValue unboxedFn = JbcSrcFunctionValue.create(unboxedHandle);
    assertThat(
            unboxedFn.call(
                ImmutableList.of(
                    StringData.forValue("s"),
                    IntegerData.forValue(3L),
                    BooleanData.TRUE,
                    IntegerData.forValue(4L))))
        .isEqualTo("s:3:true:4.0");
    assertThat(
            unboxedFn
                .bind(ImmutableList.of(StringData.forValue("b"), IntegerData.forValue(8L)))
                .call(ImmutableList.of(BooleanData.FALSE, 2L)))
        .isEqualTo("b:8:false:2.0");

    MethodHandle doubleHandle =
        lookup.findStatic(
            JbcSrcFunctionValueTest.class,
            "acceptDouble",
            MethodType.methodType(double.class, double.class));
    JbcSrcFunctionValue doubleFn = JbcSrcFunctionValue.create(doubleHandle);
    assertThat(doubleFn.call(ImmutableList.of(IntegerData.forValue(3L)))).isEqualTo(6.0d);
    assertThat(doubleFn.bind(ImmutableList.of(IntegerData.forValue(4L))).call(ImmutableList.of()))
        .isEqualTo(8.0d);

    MethodHandle longHandle =
        lookup.findStatic(
            JbcSrcFunctionValueTest.class,
            "acceptLong",
            MethodType.methodType(long.class, long.class));
    JbcSrcFunctionValue longFn = JbcSrcFunctionValue.create(longHandle);
    assertThat(longFn.call(ImmutableList.of(5.0d))).isEqualTo(6L);
    assertThat(longFn.bind(ImmutableList.of(7.0d)).call(ImmutableList.of())).isEqualTo(8L);
  }

  @Test
  public void bind_preservesRenderContextOffsetAndIgnoresExtraArgs() throws Throwable {
    MethodHandles.Lookup lookup = MethodHandles.lookup();

    MethodHandle withRcHandle =
        lookup.findStatic(
            JbcSrcFunctionValueTest.class,
            "withRenderContextTarget",
            MethodType.methodType(
                String.class, RenderContext.class, SoyValue.class, SoyValue.class));
    JbcSrcFunctionValue boundWithRc =
        JbcSrcFunctionValue.create(withRcHandle).bind(ImmutableList.of("first", 9L, "ignored"));
    assertThat(boundWithRc.withRenderContext(null).call(ImmutableList.of())).isEqualTo("first|9");

    MethodHandle noArgsHandle =
        lookup.findStatic(
            JbcSrcFunctionValueTest.class, "noArgs", MethodType.methodType(long.class));
    JbcSrcFunctionValue noArgsFn = JbcSrcFunctionValue.create(noArgsHandle);
    assertThat(noArgsFn.bind(ImmutableList.of("extra")).call(ImmutableList.of("more")))
        .isEqualTo(42L);
  }

  @Test
  public void adaptReturn_collectionsDeepUnconverted() {
    ImmutableList<SoyValueProvider> unboxedList =
        ImmutableList.of(StringData.forValue("a"), StringData.forValue("b"));
    Object adaptedImmutableList = JbcSrcFunctionValue.adaptReturn(unboxedList, ImmutableList.class);
    assertThat(adaptedImmutableList).isInstanceOf(ImmutableList.class);
    assertThat(adaptedImmutableList).isEqualTo(ImmutableList.of("a", "b"));

    Object adaptedList = JbcSrcFunctionValue.adaptReturn(unboxedList, List.class);
    assertThat(adaptedList).isEqualTo(ImmutableList.of("a", "b"));

    ImmutableList<SoyValueProvider> listWithNull =
        ImmutableList.of(StringData.forValue("a"), NullData.INSTANCE);
    assertThat((List<?>) JbcSrcFunctionValue.adaptReturn(listWithNull, List.class))
        .containsExactly("a", null)
        .inOrder();

    ImmutableList<SoyValueProvider> nestedList =
        ImmutableList.of(ListImpl.forProviderList(ImmutableList.of(StringData.forValue("nested"))));
    assertThat(JbcSrcFunctionValue.adaptReturn(nestedList, ImmutableList.class))
        .isEqualTo(ImmutableList.of(ImmutableList.of("nested")));

    SoySet soySet =
        SetImpl.forProviderSet(ImmutableSet.of(StringData.forValue("x"), StringData.forValue("y")));
    Object adaptedImmutableSet = JbcSrcFunctionValue.adaptReturn(soySet, ImmutableSet.class);
    assertThat(adaptedImmutableSet).isInstanceOf(ImmutableSet.class);
    assertThat(adaptedImmutableSet).isEqualTo(ImmutableSet.of("x", "y"));

    Object adaptedSet = JbcSrcFunctionValue.adaptReturn(soySet, Set.class);
    assertThat((Set<?>) adaptedSet).containsExactly("x", "y").inOrder();
  }

  @Test
  public void adaptReturn_collectionsToSoyValue_returnsBoxed() {
    ImmutableList<SoyValueProvider> unboxedList =
        ImmutableList.of(StringData.forValue("a"), StringData.forValue("b"));
    Object adaptedSoyList = JbcSrcFunctionValue.adaptReturn(unboxedList, SoyValue.class);
    assertThat(adaptedSoyList).isInstanceOf(SoyList.class);
    assertThat(((SoyList) adaptedSoyList).asJavaList())
        .containsExactly(StringData.forValue("a"), StringData.forValue("b"))
        .inOrder();

    SoySet soySet =
        SetImpl.forProviderSet(ImmutableSet.of(StringData.forValue("x"), StringData.forValue("y")));
    Object adaptedSoySet = JbcSrcFunctionValue.adaptReturn(soySet, SoyValue.class);
    assertThat(adaptedSoySet).isSameInstanceAs(soySet);
  }

  @Test
  public void adaptReturn_unboxedScalarsAndProtosToSoyValue_returnsBoxed() {
    assertThat(JbcSrcFunctionValue.adaptReturn("a", SoyValue.class))
        .isEqualTo(StringData.forValue("a"));
    assertThat(JbcSrcFunctionValue.adaptReturn(7L, SoyValue.class))
        .isEqualTo(IntegerData.forValue(7));
    assertThat(JbcSrcFunctionValue.adaptReturn(3.5d, SoyValue.class))
        .isEqualTo(FloatData.forValue(3.5));
    assertThat(JbcSrcFunctionValue.adaptReturn(true, SoyValue.class)).isEqualTo(BooleanData.TRUE);
    Message proto = FileDescriptorProto.getDefaultInstance();
    assertThat(JbcSrcFunctionValue.adaptReturn(proto, SoyValue.class))
        .isEqualTo(SoyProtoValue.create(proto));
  }

  @Test
  public void adaptReturn_nullishValues() {
    assertThat(JbcSrcFunctionValue.adaptReturn(null, String.class)).isNull();
    assertThat(JbcSrcFunctionValue.adaptReturn(null, SoyValue.class)).isNull();
    assertThat(JbcSrcFunctionValue.adaptReturn(NullData.INSTANCE, SoyValue.class)).isNull();
    assertThat(JbcSrcFunctionValue.adaptReturn(UndefinedData.INSTANCE, String.class)).isNull();
    assertThat(JbcSrcFunctionValue.adaptReturn(UndefinedData.INSTANCE, StringData.class)).isNull();
    assertThat(JbcSrcFunctionValue.adaptReturn(UndefinedData.INSTANCE, SoyValue.class))
        .isSameInstanceAs(UndefinedData.INSTANCE);
    assertThat(JbcSrcFunctionValue.adaptReturn(UndefinedData.INSTANCE, Object.class))
        .isSameInstanceAs(UndefinedData.INSTANCE);
  }

  @Test
  public void adaptReturn_boxedValues_respectSoyValueReturnType() {
    assertThat(JbcSrcFunctionValue.adaptReturn(StringData.forValue("a"), Object.class))
        .isEqualTo("a");
    assertThat(JbcSrcFunctionValue.adaptReturn(StringData.forValue("a"), SoyValue.class))
        .isEqualTo(StringData.forValue("a"));
  }

  @Test
  public void adaptReturn_numericCoercion() {
    assertThat(JbcSrcFunctionValue.adaptReturn(IntegerData.forValue(3), double.class))
        .isEqualTo(3.0);
    assertThat(JbcSrcFunctionValue.adaptReturn(FloatData.forValue(3.0), long.class)).isEqualTo(3L);
  }
}
