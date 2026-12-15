/*
 * Copyright 2025 Google Inc.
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

import com.google.auto.value.AutoValue;
import com.google.common.base.Preconditions;
import com.google.common.base.VerifyException;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.protobuf.Message;
import com.google.template.soy.base.internal.FunctionalInterfaceUtil;
import com.google.template.soy.base.internal.NumericCoercions;
import com.google.template.soy.data.LoggingAdvisingAppendable;
import com.google.template.soy.data.SoyValue;
import com.google.template.soy.data.SoyValueConverter;
import com.google.template.soy.data.SoyValueUnconverter;
import com.google.template.soy.data.restricted.UndefinedData;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandleProxies;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/** Runtime type for function pointers. */
@AutoValue
public abstract class JbcSrcFunctionValue extends SoyValue {

  private static final MethodHandle ADAPT_RETURN;
  private static final MethodHandle ADAPT_ARG_TO_SOY_VALUE;

  static {
    try {
      MethodHandles.Lookup lookup = MethodHandles.lookup();

      ADAPT_RETURN =
          lookup.findStatic(
              JbcSrcFunctionValue.class,
              "adaptReturn",
              MethodType.methodType(Object.class, Object.class, Class.class));
      ADAPT_ARG_TO_SOY_VALUE =
          lookup.findStatic(
              JbcSrcFunctionValue.class,
              "adaptArgToSoyValue",
              MethodType.methodType(SoyValue.class, Object.class, Class.class));
    } catch (ReflectiveOperationException e) {
      throw new VerifyException(e);
    }
  }

  public static JbcSrcFunctionValue create(MethodHandle methodHandle) {
    return new AutoValue_JbcSrcFunctionValue(methodHandle);
  }

  public abstract MethodHandle getHandle();

  public JbcSrcFunctionValue bind(ImmutableList<?> args) {
    if (args.isEmpty()) {
      return this;
    }
    int offset = hasRenderContext() ? 1 : 0;
    MethodType type = getHandle().type();
    int count = Math.min(args.size(), type.parameterCount() - offset);
    if (count <= 0) {
      return this;
    }
    Object[] adapted = new Object[count];
    for (int i = 0; i < count; i++) {
      adapted[i] = adaptExternValue(args.get(i), type.parameterType(offset + i));
    }
    return create(MethodHandles.insertArguments(getHandle(), offset, adapted));
  }

  private boolean hasRenderContext() {
    return getHandle().type().parameterCount() > 0
        && getHandle().type().parameterType(0).equals(RenderContext.class);
  }

  public JbcSrcFunctionValue withRenderContext(RenderContext renderContext) {
    if (!hasRenderContext()) {
      return this;
    }
    return create(MethodHandles.insertArguments(getHandle(), 0, renderContext));
  }

  /** Must be boxed because we can't know whether this depends on an async extern. */
  public Object call(ImmutableList<?> args) throws Throwable {
    MethodType type = getHandle().type();
    int paramCount = type.parameterCount();
    int provided = Math.min(args.size(), paramCount);
    Object[] adapted = new Object[paramCount];
    int count = 0;
    for (int i = 0; i < provided; i++) {
      adapted[count++] = adaptExternValue(args.get(i), type.parameterType(i));
    }
    for (int i = provided; i < paramCount; i++) {
      Class<?> paramType = type.parameterType(i);
      if (SoyValue.class.isAssignableFrom(paramType)) {
        adapted[count++] = UndefinedData.INSTANCE;
      } else if (!paramType.isPrimitive()) {
        adapted[count++] = null;
      } else {
        break;
      }
    }
    if (count < paramCount) {
      adapted = Arrays.copyOf(adapted, count);
    }
    return getHandle().invokeWithArguments(adapted);
  }

  public <T> T asInstance(Class<T> iface) {
    Method functionalMethod = FunctionalInterfaceUtil.getMethod(iface);
    if (functionalMethod == null) {
      throw new IllegalArgumentException("Not a functional interface: " + iface);
    }

    MethodHandle handle = getHandle();
    // This handle is a compiled extern method. So parameters and return type may be anything from
    // java primitives, to java objects, to soy values.
    //   (int, List, SoyValue): SoyValue

    int paramCount = functionalMethod.getParameterCount();
    int handleParamCount = handle.type().parameterCount();
    if (handleParamCount > paramCount) {
      Object[] omittedArgs = new Object[handleParamCount - paramCount];
      boolean canBind = true;
      for (int i = paramCount; i < handleParamCount; i++) {
        Class<?> paramType = handle.type().parameterType(i);
        if (SoyValue.class.isAssignableFrom(paramType)) {
          omittedArgs[i - paramCount] = UndefinedData.INSTANCE;
        } else if (!paramType.isPrimitive()) {
          omittedArgs[i - paramCount] = null;
        } else {
          canBind = false;
          break;
        }
      }
      if (canBind) {
        handle = MethodHandles.insertArguments(handle, paramCount, omittedArgs);
        handleParamCount = paramCount;
      }
    }
    int adaptCount = Math.min(paramCount, handleParamCount);
    MethodHandle[] argFilters = new MethodHandle[adaptCount];
    for (int i = 0; i < adaptCount; i++) {
      argFilters[i] = null;
      Class<?> expected = handle.type().parameterType(i);
      Class<?> provided = functionalMethod.getParameterTypes()[i];
      if (SoyValue.class.isAssignableFrom(expected) && !SoyValue.class.isAssignableFrom(provided)) {
        argFilters[i] = MethodHandles.insertArguments(ADAPT_ARG_TO_SOY_VALUE, 1, provided);
      }
    }
    handle = MethodHandles.filterArguments(handle, 0, argFilters);
    if (handleParamCount < paramCount) {
      handle =
          MethodHandles.dropArguments(
              handle,
              handleParamCount,
              Arrays.copyOfRange(
                  functionalMethod.getParameterTypes(), handleParamCount, paramCount));
    }
    // If the handle previously had SoyValue parameters, now the parameters match the functional
    // interface params.
    //   (int, List, String): SoyValue

    MethodHandle returnFilter =
        MethodHandles.insertArguments(ADAPT_RETURN, 1, functionalMethod.getReturnType());
    returnFilter =
        returnFilter.asType(returnFilter.type().changeParameterType(0, handle.type().returnType()));
    handle = MethodHandles.filterReturnValue(handle, returnFilter);
    //   (int, List, String): long

    return MethodHandleProxies.asInterfaceInstance(iface, handle);
  }

  @Override
  public SoyValue checkNullishFunction() {
    return this;
  }

  @Override
  public final boolean coerceToBoolean() {
    return true;
  }

  @Override
  public final String coerceToString() {
    return String.format("** FOR DEBUGGING ONLY: %s **", getHandle());
  }

  @Override
  public final void render(LoggingAdvisingAppendable appendable) {
    throw new IllegalStateException(
        "Cannot print function types; this should have been caught during parsing.");
  }

  @Override
  public String getSoyTypeName() {
    return "function";
  }

  public static Method getOnlyStaticMethodNamed(Class<?> clazz, String name) {
    Method method = null;
    for (Method declaredMethod : clazz.getDeclaredMethods()) {
      if (Modifier.isStatic(declaredMethod.getModifiers())
          && declaredMethod.getName().equals(name)) {
        Preconditions.checkArgument(
            method == null, "Multiple methods %s %s", method, declaredMethod);
        method = declaredMethod;
      }
    }
    return Preconditions.checkNotNull(method, "%s#%s", clazz.getName(), name);
  }

  /**
   * Adapts a value between two jbcsrc runtime representations of the same Soy value (e.g. a boxed
   * {@link SoyValue} vs. an unboxed {@code List<SoyValueProvider>}), as when a function pointer's
   * static types differ from the extern's. Unlike {@link SoyValueUnconverter} (and {@link
   * #adaptReturn}), this stays within jbcsrc's runtime types and does not recursively unconvert
   * collection elements into plain Java objects.
   */
  @Nullable
  public static Object adaptExternValue(@Nullable Object val, Class<?> expected) {
    if (SoyValue.class.isAssignableFrom(expected)) {
      return val instanceof SoyValue sv ? sv : SoyValueConverter.INSTANCE.convert(val).resolve();
    }
    if (val instanceof SoyValue sv) {
      if (sv.isNullish() && !expected.isPrimitive()) {
        return null;
      }
      if (expected == String.class) {
        return sv.stringValue();
      } else if (expected == boolean.class) {
        return sv.booleanValue();
      } else if (expected == long.class) {
        return sv.longValue();
      } else if (expected == double.class) {
        return sv.numberValue();
      } else if (Message.class.isAssignableFrom(expected)) {
        return sv.getProto();
      } else if (expected == List.class) {
        return sv.asJavaList();
      }
    }
    if (expected == double.class && val instanceof Long l) {
      return l.doubleValue();
    } else if (expected == long.class && val instanceof Double d) {
      return NumericCoercions.safeLong(d);
    }
    return val;
  }

  /**
   * Adapts the return value of a Soy function to the return type of a Java functional interface.
   *
   * <p>Soy null becomes Java null, and so does undefined unless {@code returnType} can hold {@link
   * UndefinedData}. Any other value is returned as a {@link SoyValue} only if {@code returnType} is
   * a {@code SoyValue} type; otherwise it is unconverted to a plain Java value, including the
   * elements of lists, sets and maps, and then coerced to a numeric or Immutable* return type.
   */
  @Nullable
  public static Object adaptReturn(@Nullable Object val, Class<?> returnType) {
    if (val instanceof List<?> || SoyValue.class.isAssignableFrom(returnType)) {
      val = SoyValueConverter.INSTANCE.convert(val).resolve();
    }
    if (val instanceof SoyValue sv) {
      if (sv.isNullish()) {
        return !sv.isNull() && returnType.isInstance(sv) ? sv : null;
      }
      if (returnType != Object.class && returnType.isInstance(sv)) {
        return sv;
      }
      val = SoyValueUnconverter.unconvert(sv);
    }
    if (val == null) {
      return null;
    }
    // TODO(b/407056315): This is probably incomplete.
    if (returnType == int.class || returnType == Integer.class) {
      return ((Number) val).intValue();
    }
    if (returnType == float.class || returnType == Float.class) {
      return ((Number) val).floatValue();
    }
    if (returnType == double.class || returnType == Double.class) {
      return ((Number) val).doubleValue();
    }
    if (returnType == long.class || returnType == Long.class) {
      return ((Number) val).longValue();
    }
    if (returnType == ImmutableList.class && val instanceof Iterable<?> iterable) {
      return ImmutableList.copyOf(iterable);
    }
    if (returnType == ImmutableSet.class && val instanceof Iterable<?> iterable) {
      return ImmutableSet.copyOf(iterable);
    }
    if (returnType == ImmutableMap.class && val instanceof Map<?, ?> map) {
      return ImmutableMap.copyOf(map);
    }
    return val;
  }

  /** Adapt value passed to Java extern from what Java passes. */
  public static SoyValue adaptArgToSoyValue(Object val, Class<?> paramType) {
    return SoyValueConverter.INSTANCE.convert(val).resolve();
  }
}
