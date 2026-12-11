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

import static com.google.common.collect.ImmutableList.toImmutableList;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Comparator.comparing;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.common.hash.Hashing;
import com.google.template.soy.base.internal.TemplateContentKind;
import com.google.template.soy.base.internal.TemplateContentKind.ElementContentKind;
import com.google.template.soy.soytree.FileMetadata.Extern;
import com.google.template.soy.soytree.FunctionTypeP;
import com.google.template.soy.soytree.ParameterP;
import com.google.template.soy.soytree.SoyTypeP;
import com.google.template.soy.soytree.SoyTypeP.HtmlTypeP;
import com.google.template.soy.soytree.SoyTypeP.LiteralTypeP;
import com.google.template.soy.soytree.SoyTypeP.NamedTypeP;
import com.google.template.soy.soytree.SoyTypeP.RecordMemberP;
import com.google.template.soy.soytree.SoyTypeP.TemplateTypeP;
import com.google.template.soy.types.AbstractIterableType;
import com.google.template.soy.types.AbstractMapType;
import com.google.template.soy.types.ExcludeType;
import com.google.template.soy.types.ExtractType;
import com.google.template.soy.types.FunctionType;
import com.google.template.soy.types.FunctionType.Parameter;
import com.google.template.soy.types.IndexedType;
import com.google.template.soy.types.IntersectionType;
import com.google.template.soy.types.NonNullableType;
import com.google.template.soy.types.NonUndefinedType;
import com.google.template.soy.types.OmitType;
import com.google.template.soy.types.PickType;
import com.google.template.soy.types.RecordType;
import com.google.template.soy.types.SanitizedType;
import com.google.template.soy.types.SanitizedType.ElementType;
import com.google.template.soy.types.SoyType;
import com.google.template.soy.types.SoyTypes;
import com.google.template.soy.types.TemplateType;
import com.google.template.soy.types.TemplateType.ParameterKind;
import com.google.template.soy.types.UnionType;
import java.util.Collection;
import java.util.List;

/** Computes stable, signature-disambiguated JVM method names for compiled Soy extern wrappers. */
final class ExternMethodNames {

  private static final ImmutableSet<SoyType.Kind> UNSERIALIZABLE_KINDS =
      ImmutableSet.of(
          SoyType.Kind.NEVER,
          SoyType.Kind.IMPLICIT,
          SoyType.Kind.NAMESPACE,
          SoyType.Kind.PROTO_TYPE,
          SoyType.Kind.PROTO_ENUM_TYPE,
          SoyType.Kind.PROTO_EXTENSION,
          SoyType.Kind.TEMPLATE_TYPE);

  private ExternMethodNames() {}

  /**
   * Returns a stable, signature-disambiguated JVM method name for a compiled extern wrapper.
   *
   * <p>When {@code extern} comes from dependency header metadata, hashes its raw serialized {@link
   * FunctionTypeP} directly (before {@code TemplateMetadataSerializer.fromProto} deserializes or
   * simplifies unions/named types), guaranteeing exact SRC-to-DEPS parity regardless of whether
   * transitive type headers are present.
   */
  static String forExtern(Extern extern) {
    FunctionTypeP signatureProto = extern.getSignatureProto();
    return signatureProto != null
        ? forExtern(extern.getName(), signatureProto)
        : forExtern(extern.getName(), extern.getSignature());
  }

  /**
   * Returns a stable, signature-disambiguated JVM method name for a compiled extern wrapper.
   *
   * <p>The name is a pure function of {@code symbol} and the declared parameter types of {@code
   * type} (applied unconditionally, independent of sibling overloads) so that distinct Soy
   * overloads whose types erase to the same JVM descriptor never collide, and adding/removing/
   * reordering overloads does not rename unaffected externs across hot-reloaded JARs.
   */
  static String forExtern(String symbol, FunctionType type) {
    FunctionTypeP.Builder signatureProto = FunctionTypeP.newBuilder();
    for (Parameter param : type.getParameters()) {
      if (!isSerializable(param.getType())) {
        // Private `{extern}`s can contain unserializable internal types (such as `never` or
        // `implicit` inside `IndexedType` properties or inferred parameters). They are never
        // exported or serialized into `.soyh` headers, so structural AST encoding is exact within
        // the single compilation unit.
        StringBuilder sb = new StringBuilder("UNSERIALIZABLE:");
        appendFallbackParamSignature(sb, type);
        return formatMethodName(symbol, sb.toString());
      }
      signatureProto.addParameters(
          FunctionTypeP.Parameter.newBuilder()
              .setType(param.getType().toProto())
              .setIsVarArgs(param.isVarArgs()));
    }
    return forExtern(symbol, signatureProto.build());
  }

  private static String forExtern(String symbol, FunctionTypeP signature) {
    StringBuilder sb = new StringBuilder();
    appendParamSignature(sb, signature);
    return formatMethodName(symbol, sb.toString());
  }

  private static String formatMethodName(String symbol, String canonicalParams) {
    // First 64 bits (16 lowercase hex chars) of SHA-256.
    String hash = Hashing.sha256().hashString(canonicalParams, UTF_8).toString().substring(0, 16);
    return symbol + "$" + hash;
  }

  /**
   * Returns whether {@code type.toProto()} will succeed without encountering an unserializable
   * internal type. Extends {@link SoyTypes#allLogicalTypes} with {@link IndexedType#getProperty}
   * and {@link TemplateType#getUseVariantType}, which {@code doToProto()} also serializes.
   */
  private static boolean isSerializable(SoyType type) {
    return SoyTypes.allLogicalTypes(type, null)
        .allMatch(t -> {
          if (UNSERIALIZABLE_KINDS.contains(t.getKind())) {
            return false;
          }
          if (t instanceof IndexedType idx) {
            return isSerializable(idx.getProperty());
          }
          if (t instanceof TemplateType tmpl) {
            return isSerializable(tmpl.getUseVariantType());
          }
          return true;
        });
  }

  private static void appendFallbackParamSignature(StringBuilder sb, FunctionType type) {
    ImmutableList<Parameter> params = type.getParameters();
    sb.append('(').append(params.size()).append(':');
    for (Parameter param : params) {
      if (param.isVarArgs()) {
        sb.append("...");
      }
      appendFallbackType(sb, param.getType());
      sb.append(',');
    }
    sb.append(')');
  }

  private static String fallbackType(SoyType type) {
    StringBuilder sb = new StringBuilder();
    appendFallbackType(sb, type);
    return sb.toString();
  }

  private static void appendFallbackSortedMembers(
      StringBuilder sb, String tag, Collection<SoyType> members) {
    ImmutableList<String> distinct =
        members.stream()
            .map(ExternMethodNames::fallbackType)
            .sorted()
            .distinct()
            .collect(toImmutableList());
    if (distinct.size() == 1) {
      sb.append(distinct.get(0));
      return;
    }
    sb.append(tag).append('(').append(String.join(",", distinct)).append(')');
  }

  /**
   * Structurally encodes a {@link SoyType} containing unserializable internal types while
   * delegating every serializable subtree (including {@link
   * com.google.template.soy.types.NamedType} with full namespace + name) to {@link
   * #appendCanonicalType(StringBuilder, SoyTypeP)}.
   */
  private static void appendFallbackType(StringBuilder sb, SoyType type) {
    if (isSerializable(type)) {
      appendCanonicalType(sb, type.toProto());
      return;
    }
    switch (type.getKind()) {
      case NEVER,
          IMPLICIT,
          NAMESPACE,
          PROTO_TYPE,
          PROTO_ENUM_TYPE,
          PROTO_EXTENSION,
          TEMPLATE_TYPE ->
          sb.append("UNSERIALIZABLE_").append(type.getKind().name());
      case ITERABLE, LIST, SET -> {
        sb.append(type.getKind().name()).append('(');
        appendFallbackType(sb, ((AbstractIterableType) type).getElementType());
        sb.append(')');
      }
      case MAP, LEGACY_OBJECT_MAP -> {
        AbstractMapType mapType = (AbstractMapType) type;
        sb.append(type.getKind().name()).append('(');
        appendFallbackType(sb, mapType.getKeyType());
        sb.append(',');
        appendFallbackType(sb, mapType.getValueType());
        sb.append(')');
      }
      case RECORD -> {
        sb.append("RECORD(");
        ((RecordType) type)
            .getMembers().stream()
                .sorted(comparing(RecordType.Member::name))
                .forEach(member -> {
                  appendLengthPrefixed(sb, member.name());
                  sb.append(member.optional() ? '?' : '!');
                  appendFallbackType(sb, member.declaredType());
                  sb.append(',');
                });
        sb.append(')');
      }
      case UNION -> appendFallbackSortedMembers(sb, "UNION", ((UnionType) type).getMembers());
      case FUNCTION -> {
        FunctionType fnType = (FunctionType) type;
        sb.append("FUNCTION(");
        appendFallbackParamSignature(sb, fnType);
        sb.append("->");
        appendFallbackType(sb, fnType.getReturnType());
        sb.append(')');
      }
      case TEMPLATE -> {
        TemplateType templateType = (TemplateType) type;
        sb.append("TEMPLATE((");
        templateType.getParameters().stream()
            .sorted(comparing(TemplateType.Parameter::getName))
            .forEach(p -> {
              appendLengthPrefixed(sb, p.getName());
              sb.append(':')
                  .append(p.getKind().name())
                  .append(':')
                  .append(p.isRequired() ? '1' : '0')
                  .append(':');
              appendFallbackType(sb, p.getType());
              sb.append(',');
            });
        sb.append(")->");
        TemplateContentKind contentKind = templateType.getContentKind();
        SoyType returnType =
            contentKind instanceof ElementContentKind elementKind
                ? ElementType.getInstance(elementKind.getTagName())
                : SanitizedType.getTypeForContentKind(contentKind.getSanitizedContentKind());
        appendCanonicalType(sb, returnType.toProto());
        sb.append(')');
      }
      case COMPUTED -> {
        switch (type) {
          case IntersectionType it ->
              appendFallbackSortedMembers(sb, "INTERSECTION", it.getMembers());
          case IndexedType idx -> {
            sb.append("INDEXED(");
            appendFallbackType(sb, idx.getType());
            sb.append(',');
            appendFallbackType(sb, idx.getProperty());
            sb.append(')');
          }
          case PickType pt -> {
            sb.append("PICK(");
            appendFallbackType(sb, pt.getType());
            sb.append(',');
            appendFallbackType(sb, pt.getKeys());
            sb.append(')');
          }
          case OmitType ot -> {
            sb.append("OMIT(");
            appendFallbackType(sb, ot.getType());
            sb.append(',');
            appendFallbackType(sb, ot.getKeys());
            sb.append(')');
          }
          case ExcludeType et -> {
            sb.append("EXCLUDE(");
            appendFallbackType(sb, et.getType());
            sb.append(',');
            appendFallbackType(sb, et.getExcluded());
            sb.append(')');
          }
          case ExtractType ext -> {
            sb.append("EXTRACT(");
            appendFallbackType(sb, ext.getType());
            sb.append(',');
            appendFallbackType(sb, ext.getExtracted());
            sb.append(')');
          }
          case NonNullableType nn -> {
            sb.append("NON_NULLABLE(");
            appendFallbackType(sb, nn.getType());
            sb.append(')');
          }
          case NonUndefinedType nu -> {
            sb.append("NON_UNDEFINED(");
            appendFallbackType(sb, nu.getType());
            sb.append(')');
          }
          default -> throw new AssertionError("Unhandled unserializable ComputedType: " + type);
        }
      }
      default -> throw new AssertionError("Unexpected unserializable SoyType: " + type);
    }
  }

  private static void appendParamSignature(StringBuilder sb, FunctionTypeP type) {
    List<FunctionTypeP.Parameter> params = type.getParametersList();
    sb.append('(').append(params.size()).append(':');
    for (FunctionTypeP.Parameter param : params) {
      if (param.getIsVarArgs()) {
        sb.append("...");
      }
      appendCanonicalType(sb, param.getType());
      sb.append(',');
    }
    sb.append(')');
  }

  private static String canonicalType(SoyTypeP type) {
    StringBuilder sb = new StringBuilder();
    appendCanonicalType(sb, type);
    return sb.toString();
  }

  private static void appendLengthPrefixed(StringBuilder sb, String s) {
    sb.append(s.length()).append(':').append(s);
  }

  private static void appendTaggedString(StringBuilder sb, String tag, String value) {
    sb.append(tag).append('(');
    appendLengthPrefixed(sb, value);
    sb.append(')');
  }

  private static void appendUnary(StringBuilder sb, String tag, SoyTypeP child) {
    sb.append(tag).append('(');
    appendCanonicalType(sb, child);
    sb.append(')');
  }

  private static void appendBinary(StringBuilder sb, String tag, SoyTypeP first, SoyTypeP second) {
    sb.append(tag).append('(');
    appendCanonicalType(sb, first);
    sb.append(',');
    appendCanonicalType(sb, second);
    sb.append(')');
  }

  private static void appendSortedMembers(
      StringBuilder sb, String tag, Collection<SoyTypeP> members) {
    ImmutableList<String> distinct =
        members.stream()
            .map(ExternMethodNames::canonicalType)
            .sorted()
            .distinct()
            .collect(toImmutableList());
    if (distinct.size() == 1) {
      sb.append(distinct.get(0));
      return;
    }
    sb.append(tag).append('(').append(String.join(",", distinct)).append(')');
  }

  /**
   * Appends an unambiguous canonical encoding of the serialized {@link SoyTypeP} structure. Both
   * SRC (via {@link SoyType#toProto}) and DEPS (via {@code ExternP.getSignature()}) pass through
   * this exact function, guaranteeing identical hashes.
   */
  private static void appendCanonicalType(StringBuilder sb, SoyTypeP type) {
    switch (type.getTypeKindCase()) {
      case PRIMITIVE -> {
        SoyTypeP.PrimitiveTypeP primitive = type.getPrimitive();
        switch (primitive) {
          case ANY,
              UNKNOWN,
              NULL,
              UNDEFINED,
              BOOL,
              NUMBER,
              INT,
              FLOAT,
              STRING,
              ATTRIBUTES,
              JS,
              CSS,
              URI,
              TRUSTED_RESOURCE_URI,
              VE_DATA,
              GBIGINT,
              REGEXP ->
              sb.append(primitive.name());
          case UNKNOWN_PRIMITIVE_TYPE, UNRECOGNIZED ->
              throw new AssertionError("Unexpected PrimitiveTypeP: " + primitive);
        }
      }
      case LITERAL -> {
        LiteralTypeP literal = type.getLiteral();
        if (literal.getValueCase() != LiteralTypeP.ValueCase.STRING_VALUE) {
          throw new AssertionError("Unexpected LiteralTypeP: " + literal.getValueCase());
        }
        appendTaggedString(sb, "LITERAL", literal.getStringValue());
      }
      case HTML -> {
        HtmlTypeP html = type.getHtml();
        if (html.getIsElement()) {
          appendTaggedString(sb, "ELEMENT", html.getTagName());
        } else {
          sb.append("HTML");
        }
      }
      case ITERABLE_ELEMENT -> appendUnary(sb, "ITERABLE", type.getIterableElement());
      case LIST_ELEMENT -> appendUnary(sb, "LIST", type.getListElement());
      case SET_ELEMENT -> appendUnary(sb, "SET", type.getSetElement());
      case MAP -> appendBinary(sb, "MAP", type.getMap().getKey(), type.getMap().getValue());
      case LEGACY_OBJECT_MAP ->
          appendBinary(
              sb,
              "LEGACY_OBJECT_MAP",
              type.getLegacyObjectMap().getKey(),
              type.getLegacyObjectMap().getValue());
      case MESSAGE -> sb.append("MESSAGE");
      case PROTO -> appendTaggedString(sb, "PROTO", type.getProto());
      case PROTO_ENUM -> appendTaggedString(sb, "PROTO_ENUM", type.getProtoEnum());
      case VE -> appendTaggedString(sb, "VE", type.getVe());
      case RECORD -> {
        sb.append("RECORD(");
        type.getRecord().getMembersList().stream()
            .sorted(comparing(RecordMemberP::getName))
            .forEach(member -> {
              appendLengthPrefixed(sb, member.getName());
              sb.append(member.getOptional() ? '?' : '!');
              appendCanonicalType(sb, member.getType());
              sb.append(',');
            });
        sb.append(')');
      }
      case UNION -> appendSortedMembers(sb, "UNION", type.getUnion().getMemberList());
      case INTERSECTION ->
          appendSortedMembers(sb, "INTERSECTION", type.getIntersection().getMemberList());
      case FUNCTION -> {
        FunctionTypeP fnType = type.getFunction();
        sb.append("FUNCTION(");
        appendParamSignature(sb, fnType);
        sb.append("->");
        appendCanonicalType(sb, fnType.getReturnType());
        sb.append(')');
      }
      case TEMPLATE -> {
        TemplateTypeP templateType = type.getTemplate();
        sb.append("TEMPLATE((");
        templateType.getParameterList().stream()
            .sorted(comparing(ParameterP::getName))
            .forEach(p -> {
              appendLengthPrefixed(sb, p.getName());
              sb.append(':')
                  .append(ParameterKind.fromProto(p.getKind()).name())
                  .append(':')
                  .append(p.getRequired() ? '1' : '0')
                  .append(':');
              appendCanonicalType(sb, p.getType());
              sb.append(',');
            });
        sb.append(")->");
        appendCanonicalType(sb, templateType.getReturnType());
        sb.append(')');
      }
      case NAMED -> {
        NamedTypeP named = type.getNamed();
        sb.append("NAMED(");
        appendLengthPrefixed(sb, named.getNamespace());
        sb.append(',');
        appendLengthPrefixed(sb, named.getName());
        sb.append(')');
      }
      case INDEXED ->
          appendBinary(sb, "INDEXED", type.getIndexed().getType(), type.getIndexed().getProperty());
      case PICK -> appendBinary(sb, "PICK", type.getPick().getType(), type.getPick().getKeys());
      case OMIT -> appendBinary(sb, "OMIT", type.getOmit().getType(), type.getOmit().getKeys());
      case EXCLUDE ->
          appendBinary(
              sb, "EXCLUDE", type.getExclude().getType(), type.getExclude().getExcludedTypes());
      case EXTRACT ->
          appendBinary(
              sb, "EXTRACT", type.getExtract().getType(), type.getExtract().getExtractedTypes());
      case NON_NULLABLE -> appendUnary(sb, "NON_NULLABLE", type.getNonNullable().getType());
      case NON_UNDEFINED -> appendUnary(sb, "NON_UNDEFINED", type.getNonUndefined().getType());
      case TYPEKIND_NOT_SET -> throw new AssertionError("Unset SoyTypeP kind: " + type);
    }
  }
}
