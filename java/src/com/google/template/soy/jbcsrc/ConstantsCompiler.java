/*
 * Copyright 2021 Google Inc.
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

import static com.google.template.soy.jbcsrc.restricted.BytecodeUtils.boxJavaPrimitive;
import static com.google.template.soy.jbcsrc.restricted.BytecodeUtils.isPossiblyAssignableFrom;
import static com.google.template.soy.jbcsrc.restricted.BytecodeUtils.newLabel;
import static com.google.template.soy.jbcsrc.restricted.BytecodeUtils.unboxJavaPrimitive;

import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableList;
import com.google.template.soy.exprtree.AbstractLocalVarDefn;
import com.google.template.soy.exprtree.DataAccessNode;
import com.google.template.soy.exprtree.ExprNode;
import com.google.template.soy.jbcsrc.ExpressionCompiler.BasicExpressionCompiler;
import com.google.template.soy.jbcsrc.internal.SoyClassWriter;
import com.google.template.soy.jbcsrc.restricted.BytecodeUtils;
import com.google.template.soy.jbcsrc.restricted.CodeBuilder;
import com.google.template.soy.jbcsrc.restricted.Expression;
import com.google.template.soy.jbcsrc.restricted.LocalVariable;
import com.google.template.soy.jbcsrc.restricted.SoyExpression;
import com.google.template.soy.jbcsrc.restricted.SoyRuntimeType;
import com.google.template.soy.jbcsrc.restricted.Statement;
import com.google.template.soy.jbcsrc.restricted.TypeInfo;
import com.google.template.soy.jbcsrc.shared.Names;
import com.google.template.soy.soytree.ConstNode;
import com.google.template.soy.soytree.PartialFileSetMetadata;
import com.google.template.soy.soytree.SoyFileNode;
import com.google.template.soy.soytree.defn.TemplateParam;
import com.google.template.soy.types.SoyType;
import java.util.Optional;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.Method;

/** Compiles byte code for {@link ConstNode}s. */
public final class ConstantsCompiler {

  static final TemplateAnalysis CONSTANT_CONTEXT =
      new TemplateAnalysis() {
        @Override
        public boolean isResolved(ExprNode ref) {
          if (ref instanceof DataAccessNode) {
            // Data access is not allowed in const context.
            throw new UnsupportedOperationException();
          }
          // Only locals in list comprehension and other globals may possibly be referenced.
          return true;
        }
      };

  private final ConstNode constant;
  private final FieldManager fields;
  private final SoyClassWriter writer;
  private final JavaSourceFunctionCompiler javaSourceFunctionCompiler;
  private final PartialFileSetMetadata fileSetMetadata;

  ConstantsCompiler(
      ConstNode constant,
      SoyClassWriter writer,
      FieldManager fields,
      JavaSourceFunctionCompiler javaSourceFunctionCompiler,
      PartialFileSetMetadata fileSetMetadata) {
    this.constant = constant;
    this.fields = fields;
    this.writer = writer;
    this.javaSourceFunctionCompiler = javaSourceFunctionCompiler;
    this.fileSetMetadata = fileSetMetadata;
  }

  static SoyRuntimeType getConstantRuntimeType(SoyType type) {
    return SoyRuntimeType.getUnboxedType(type).orElseGet(() -> SoyRuntimeType.getBoxedType(type));
  }

  static Method getConstantMethodWithRenderContext(String symbol, SoyType type) {
    return new Method(
        symbol,
        getConstantRuntimeType(type).runtimeType(),
        new Type[] {BytecodeUtils.RENDER_CONTEXT_TYPE});
  }

  static Method getConstantMethodWithoutRenderContext(String symbol, SoyType type) {
    return new Method(symbol, getConstantRuntimeType(type).runtimeType(), new Type[] {});
  }

  public void compile() {
    String javaClassName =
        Names.javaClassNameFromSoyNamespace(
            constant.getNearestAncestor(SoyFileNode.class).getNamespace());
    TypeInfo javaClass = TypeInfo.createClass(javaClassName);

    SoyRuntimeType constantType = getConstantRuntimeType(constant.getVar().type());
    Type methodType = constantType.runtimeType();

    Label start = newLabel();
    Label end = newLabel();
    if (ExpressionCompiler.canCompileToConstant(constant, constant.getExpr())) {
      BasicExpressionCompiler constantCompiler =
          ExpressionCompiler.createConstantCompiler(
              constant,
              CONSTANT_CONTEXT,
              new SimpleLocalVariableManager(
                  javaClass.type(),
                  new Type[] {},
                  ImmutableList.of(),
                  start,
                  end,
                  /* isStatic= */ true),
              javaSourceFunctionCompiler,
              fileSetMetadata);
      SoyExpression expression =
          constantCompiler.compile(constant.getExpr()).coerceTo(constantType).toMaybeConstant();
      Expression value =
          expression.isConstant()
              ? expression
              : fields.addStaticField("const$" + constant.getVar().name(), expression).accessor();

      Preconditions.checkArgument(
          isPossiblyAssignableFrom(methodType, expression.soyRuntimeType().runtimeType()),
          "expected %s to be assignable from %s @%s",
          methodType,
          expression.soyRuntimeType().runtimeType(),
          constant.getSourceLocation());
      Statement.returnExpression(value)
          .labelStart(start)
          .labelEnd(end)
          .writeMethod(
              methodAccess(),
              getConstantMethodWithoutRenderContext(
                  constant.getVar().name(), constant.getVar().type()),
              writer);
    } else {
      Method method =
          getConstantMethodWithRenderContext(constant.getVar().name(), constant.getVar().type());
      TemplateVariableManager variableSet =
          new TemplateVariableManager(
              javaClass.type(),
              method.getArgumentTypes(),
              ImmutableList.of(StandardNames.RENDER_CONTEXT),
              start,
              end,
              /* isStatic= */ true,
              TemplateVariableManager.NO_RUNTIME_TYPE_KNOWN);

      Expression renderContext = variableSet.getParamByName(StandardNames.RENDER_CONTEXT);
      RenderContextExpression renderContextExpr = new RenderContextExpression(renderContext);
      TemplateParameterLookup variables =
          new ConstantVariables(variableSet, Optional.of(renderContextExpr));

      BasicExpressionCompiler expressionCompiler =
          ExpressionCompiler.createBasicCompiler(
              constant,
              CONSTANT_CONTEXT,
              variables,
              variableSet,
              javaSourceFunctionCompiler,
              fileSetMetadata,
              ExpressionDetacher.NullDetatcher.INSTANCE);

      SoyExpression buildConstValue =
          expressionCompiler.compile(constant.getExpr()).coerceTo(constantType);
      Preconditions.checkArgument(
          isPossiblyAssignableFrom(methodType, buildConstValue.soyRuntimeType().runtimeType()),
          "expected %s to be assignable from %s @%s",
          methodType,
          buildConstValue.soyRuntimeType().runtimeType(),
          constant.getSourceLocation());

      String constKey = javaClassName + "#" + constant.getVar().name();

      boolean constIsPrimitive = BytecodeUtils.isPrimitive(methodType);
      var constScope = variableSet.enterScope();
      LocalVariable tmpVar = constScope.createTemporary("tmp", BytecodeUtils.OBJECT.type());
      Statement initTmp = tmpVar.initialize(renderContextExpr.getConst(constKey));
      Statement storeLocal =
          tmpVar.store(
              constIsPrimitive ? boxJavaPrimitive(methodType, buildConstValue) : buildConstValue);
      Statement storeConst = renderContextExpr.storeConst(constKey, tmpVar);
      Expression returnValue =
          constIsPrimitive
              ? unboxJavaPrimitive(methodType, tmpVar)
              : tmpVar.checkedCast(method.getReturnType());

      // Implements a lazily initialized, memoized value. Memoization ensures that values appear
      // constant even if their initializer is not idempotent. The value is memoized into the
      // RenderContext, which is more or less request scoped. Request scoped storage (rather than
      // Java
      // static memory) is necessary because constants can be initialized via externs that depend on
      // request scoped data (via type="instance").
      var scopeExit = constScope.exitScopeMarker();
      new Statement(Statement.Kind.TERMINAL) {
        @Override
        protected void doGen(CodeBuilder adapter) {
          /*
            public static T constant(RenderContext r) {
              Object tmp = r.getConst("key");
              if (tmp == null) {
                goto END;
              }
              tmp = ...;
              r.storeConst("key", tmp);
              END;
              return (T) tmp;
            }
          */
          adapter.mark(start);
          initTmp.gen(adapter);
          tmpVar.gen(adapter);
          adapter.ifNonNull(end);
          storeLocal.gen(adapter);
          storeConst.gen(adapter);
          adapter.mark(end);
          returnValue.gen(adapter);
          adapter.returnValue();
          adapter.mark(scopeExit);
          variableSet.generateTableEntries(adapter);
        }
      }.writeMethod(methodAccess(), method, writer);
    }
  }

  private int methodAccess() {
    // Same issue as TemplateCompiler#methodAccess
    return (constant.isExported() ? Opcodes.ACC_PUBLIC : 0) | Opcodes.ACC_STATIC;
  }

  static final class ConstantVariables implements TemplateParameterLookup {
    private final LocalVariableManager variableSet;
    private final Optional<RenderContextExpression> renderContext;

    ConstantVariables(
        LocalVariableManager variableSet, Optional<RenderContextExpression> renderContext) {
      this.renderContext = renderContext;
      this.variableSet = variableSet;
    }

    static UnsupportedOperationException unsupported() {
      return new UnsupportedOperationException(
          "This method isn't supported in constants compilation context");
    }

    @Override
    public LocalVariable getStackFrame() {
      throw unsupported();
    }

    @Override
    public Expression getParam(TemplateParam param) {
      throw unsupported();
    }

    @Override
    public Optional<Expression> getParamsRecord() {
      throw unsupported();
    }

    @Override
    public Expression getLocal(AbstractLocalVarDefn<?> local) {
      return variableSet.getVariable(local);
    }

    @Override
    public Expression getLocal(SyntheticVarName varName) {
      throw unsupported();
    }

    @Override
    public RenderContextExpression getRenderContext() {
      return renderContext.orElseThrow(ConstantVariables::unsupported);
    }

    @Override
    public AppendableExpression getAppendable() {
      throw unsupported();
    }
  }
}
