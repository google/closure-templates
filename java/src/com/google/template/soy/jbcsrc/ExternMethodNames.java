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

import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.common.hash.Hashing;
import com.google.protobuf.CodedOutputStream;
import com.google.template.soy.soytree.FileMetadata.Extern;
import com.google.template.soy.soytree.FunctionTypeP;
import com.google.template.soy.types.FunctionType;
import com.google.template.soy.types.FunctionType.Parameter;
import java.io.IOException;

/** Computes stable, signature-disambiguated JVM method names for compiled Soy extern wrappers. */
final class ExternMethodNames {

  private ExternMethodNames() {}

  /**
   * Returns a stable, signature-disambiguated JVM method name for a compiled extern wrapper.
   *
   * <p>Hashes {@link Extern#getSignatureProto()} (the raw serialized {@link FunctionTypeP} on DEPS
   * before {@code TemplateMetadataSerializer.fromProto} deserializes or simplifies unions/named
   * types, or lazily serialized on SRC), guaranteeing exact SRC-to-DEPS parity regardless of
   * whether transitive type headers are present.
   */
  static String forExtern(Extern extern) {
    try {
      return forExtern(extern.getName(), extern.getSignatureProto());
    } catch (UnsupportedOperationException e) {
      // Private externs can occasionally contain unserializable internal types (e.g. `never`).
      // They are never exported to `.soyh` headers, so hashing param strings suffices locally.
      return formatMethodName(extern.getName(), fallbackSignature(extern.getSignature()));
    }
  }

  /**
   * Returns a stable, signature-disambiguated JVM method name for a compiled extern wrapper.
   *
   * <p>The name is a pure function of {@code symbol} and the declared parameter types of {@code
   * type} (excluding top-level parameter names and return type, applied unconditionally independent
   * of sibling overloads) so that distinct Soy overloads whose types erase to the same JVM
   * descriptor never collide, and adding/removing/reordering overloads does not rename unaffected
   * externs across hot-reloaded JARs.
   */
  static String forExtern(String symbol, FunctionType type) {
    try {
      return forExtern(symbol, type.toProto().getFunction());
    } catch (UnsupportedOperationException e) {
      return formatMethodName(symbol, fallbackSignature(type));
    }
  }

  private static String forExtern(String symbol, FunctionTypeP signature) {
    FunctionTypeP.Builder paramsOnly = FunctionTypeP.newBuilder();
    for (FunctionTypeP.Parameter param : signature.getParametersList()) {
      paramsOnly.addParameters(
          FunctionTypeP.Parameter.newBuilder()
              .setType(param.getType())
              .setIsVarArgs(param.getIsVarArgs()));
    }
    return hashProto(symbol, paramsOnly.build());
  }

  private static String hashProto(String symbol, FunctionTypeP paramsOnly) {
    byte[] bytes = new byte[paramsOnly.getSerializedSize()];
    CodedOutputStream out = CodedOutputStream.newInstance(bytes);
    out.useDeterministicSerialization();
    try {
      paramsOnly.writeTo(out);
    } catch (IOException e) {
      throw new AssertionError(e);
    }
    out.checkNoSpaceLeft();
    return formatMethodName(symbol, bytes);
  }

  private static byte[] fallbackSignature(FunctionType type) {
    StringBuilder sb = new StringBuilder("UNSERIALIZABLE:");
    for (Parameter param : type.getParameters()) {
      sb.append(param.isVarArgs() ? "..." : "").append(param.getType()).append(',');
    }
    return sb.toString().getBytes(UTF_8);
  }

  private static String formatMethodName(String symbol, byte[] bytes) {
    // First 64 bits (16 lowercase hex chars) of SHA-256.
    String hash = Hashing.sha256().hashBytes(bytes).toString().substring(0, 16);
    return symbol + "$" + hash;
  }
}
