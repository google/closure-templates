<!-- disableFinding(LINK_RELATIVE_G3DOC) -->

# Creating an External Function

go/soy-externs

<div class="pg-default" data-polyglot="TypeScript"></div>

[TOC]

Soy allows users to write custom functions that templates can call. This is
useful for when there is some logic that is difficult or impossible to express
using Soy language features and for which there is not an existing
[built-in function](../reference/functions.md).

There are two ways to define custom functions: via the `{extern}` command (this
page) and via [plugins](plugins). All new custom functions should use the
`{extern}` command.

## When to define a custom function

Both templates and custom functions allow you to encapsulate logic that can be
called repeatedly from various templates. If the routine needs to produce
`SanitizedContent` -- e.g. `html`, `uri`, `attributes`, etc -- usually a
`{template}` is the best way to define it. Otherwise, if the routine needs to
produce other data types -- e.g. `int`, `float`, `string`, `Message`, etc -- a
custom function is the only mechanism that will work.

Some good use cases for custom functions include:

*   Custom date or number formatting
*   Complex math functions
*   Date calculations
*   Sorting or aggregating datastructures
*   ...

All of the above are difficult or impossible to implement in a plain template.
For these reasons Soy allows for users to write custom functions.

## How do I define an external function?

### 1. Define the function signature in a Soy file

Add an `{extern}` command at the top of a Soy file, above any templates. Usually
you will want to prefix the command with `export`, which makes the function
callable from other Soy files.

Within the `{extern}` command you define the Soy function signature in the form:

`functionName: (paramName: paramType, ....) => returnType`

This signature defines how the external function will interact with the Soy type
checking system. Param names only serve for documentation purposes.

```soy
import {ImageUrlOptions} from 'photos/service/image_url_options.proto';

{export extern imageUrl: (url: uri, options: ImageUrlOptions) => uri}
  ...
{/extern}
```

Function overloads are supported, meaning that you can define multiple external
functions in the same Soy file that have the same function name, as long as the
return types are the same and the parameter count and types are non-ambiguous.
For example, the following example is legal:

```soy
{extern toInt: (s: string) => int}...{/extern}
{extern toInt: (s: string, radix: int) => int}...{/extern}
{extern toInt: (s: float) => int}...{/extern}
```

### 2. Define and connect the Java backend implementation

If you want to call the external function during server side rendering you must
implement the external function in Java.

The most common way to do this is to implement the function as a `public static`
method in some Java class.

```java
package com.google.apps.framework.modulesets.soyplugins;

...

public class StaticRuntime {

  public static SafeUrl imageUrlFromOptions(SafeUrl url, ImageUrlOptions options) {
    ...
  }
}
```

To connect the function definition to the Java implementation add a `{javaimpl}`
command inside the `{extern}` command, matching the `class`, `method`, `params`,
and `return` attributes to the exact values from the implementation class.

```soy
{export extern ...}
  {javaimpl class="com.google.apps.framework.modulesets.soyplugins.StaticRuntime"
      method="imageUrlFromOptions"
      params="com.google.common.html.types.SafeUrl, com.google.photos.proto.photos.proto2api.ImageUrlOptions"
      return="com.google.common.html.types.SafeUrl" /}
{/extern}
```

If the static method is defined on a Java interface you must add
`type="static_interface"` to the `{javaimpl}` command.

See below for the [complete list of supported types](#javatypes).

It is also possible to implement the Java code as an instance method. If `class`
is the name of a concrete class and `method` is an instance method add
`type="instance"` to the `{javaimpl}` command. If `class` is the name of an
interface then add `type="interface"`.

Both of these options require that an instance is provided to the Soy compiler
whose name is equal to the `class` attribute. When using the `SoySauce` or
`SoyTofu` APIs directly, this can be done by calling the renderer's
`setPluginInstances` method.

### 3. Define and connect the JavaScript backend implementation

If you want to call the external function during client side rendering you must
implement the external function in JavaScript.

Define the JavaScript function inside any JavaScript file. The JavaScript
namespace must be defined with either `goog.provide` or `goog.module`.

<section class="polyglot">

###### JavaScript {.pg-tab}

```javascript
goog.module('apps.photos.imageurl');
goog.module.declareLegacyNamespace();

exports.formatForSoyFromOptions = function(url, options) {
  ...
}
```

The `{jsimpl}` command specifies the namespace and function name.

```soy
{export extern ...}
  {jsimpl namespace="apps.photos.imageurl" function="formatForSoyFromOptions" /}
{/extern}
```

###### TypeScript {.pg-tab}

```typescript
import {SafeUrl} from 'safevalues';

export function formatForSoyFromOptions(url: SafeUrl, options: ImageUrlOptionsProto) : SafeUrl {
  ...
}
```

The `{jsimpl}` command specifies the TypeScript path namespace and function
name.

```soy
{export extern ...}
  {jsimpl namespace="google3.java.apps.photos.imageurl" function="formatForSoyFromOptions" /}
{/extern}
```

</section>

The parameter values are passed directly from the Soy JavaScript runtime to the
function implementation. For information about how Soy types correspond to
JavaScript data types, see [Types](../reference/types.md).

Note that while overloads are supported in external function definitions, all
overloaded external functions must be implemented with the same JavaScript
function.

### 4. Use It!

At this point, you can start calling your external function from your templates.
For example:

```soy
import {imageUrlFromOptions} from 'path/to/functions.soy';

{template foo}
  {@param uri: uri}
  <img src="{imageUrlFromOptions($uri, ImageUrlOptions())}" alt="My Image"/>
{/template}
```

## Supported type mappings between Soy and Java {#javatypes}

| Soy type               | Allowed Java types                                     | Notes              |
| ---------------------- | ------------------------------------------------------ | ------------------ |
| `int`                  | `int`\*, `java.lang.Integer`, `long`\*,                | Integer overflow   |
:                        : `java.lang.Long`                                       : throws a runtime   :
:                        :                                                        : error.             :
| `float`                | `double`\*, `java.lang.Double`, `float`\*,             |                    |
:                        : `java.lang.Float`                                      :                    :
| `number`               | `double`\*, `java.lang.Double`, `java.lang.Number`     | `number` is an     |
:                        :                                                        : alias for          :
:                        :                                                        : `int|float`.       :
| `gbigint`              | `java.math.BigInteger`                                 |                    |
| `string`               | `java.lang.String`                                     |                    |
| `bool`                 | `boolean`*, `java.lang.Boolean`                        |                    |
| `Message`              | `com.google.protobuf.Message`                          |                    |
| protos                 | Return: the proto message Java type<br/> Param: the    |                    |
:                        : exact type or `com.google.protobuf.Message`            :                    :
| proto enums            | the proto enum Java type                               |                    |
| `uri`                  | `com.google.common.html.types.SafeUrl`,                |                    |
:                        : `com.google.common.html.types.SafeUrlProto`            :                    :
| `trusted_resource_uri` | `com.google.common.html.types.TrustedResourceUrl`,     |                    |
:                        : `com.google.common.html.types.TrustedResourceUrlProto` :                    :
| `html`                 | `com.google.common.html.types.SafeHtml`,               |                    |
:                        : `com.google.common.html.types.SafeHtmlProto`,          :                    :
:                        : `com.google.template.soy.data.SanitizedContent`        :                    :
| `attributes`           | `com.google.template.soy.data.SanitizedContent`        |                    |
| `iterable<?>`          | Return: `? extends java.lang.Iterable`<br/> Param:     |                    |
:                        : `java.lang.Iterable` or                                :                    :
:                        : `com.google.template.soy.data.SoyValue`                :                    :
| `list<?>`              | Return: `? extends java.lang.Iterable`<br/> Param: `?  |                    |
:                        : super com.google.common.collect.ImmutableList`         :                    :
:                        : (excluding `Object`),                                  :                    :
:                        : `com.google.template.soy.data.SoyValue`                :                    :
| `set<?>`               | Return: `? extends java.lang.Iterable`<br/> Param: `?  |                    |
:                        : super com.google.common.collect.ImmutableSet`          :                    :
:                        : (excluding `Object`)                                   :                    :
| `map<?,?>`             | Return: `? extends java.util.Map`<br/> Param:          |                    |
:                        : `java.util.Map`,                                       :                    :
:                        : `com.google.common.collect.ImmutableMap`               :                    :
| records                | Return: `? extends java.util.Map`,                     | `null` values      |
:                        : `com.google.template.soy.data.SoyRecord`<br/> Param\:  : provided as Java   :
:                        : `java.util.Map`,                                       : `null` if the Java :
:                        : `com.google.common.collect.ImmutableMap`,              : map type allows    :
:                        : `com.google.template.soy.data.SoyRecord`               : null values,       :
:                        :                                                        : otherwise as       :
:                        :                                                        : `NullData`.        :
:                        :                                                        : `undefined` values :
:                        :                                                        : provided as        :
:                        :                                                        : `UndefinedData`.   :
| unions                 | `java.lang.Object`,                                    | All unions other   |
:                        : `com.google.template.soy.data.SoyValue`                : than `int|float`   :
:                        :                                                        : and single-type    :
:                        :                                                        : nullish unions     :
:                        :                                                        : (see [Nullish      :
:                        :                                                        : types](#nullish)). :
| `any`                  | `java.lang.Object`,                                    | See [Nullish       |
:                        : `com.google.template.soy.data.SoyValue`                : types](#nullish)   :
:                        :                                                        : for `null` and     :
:                        :                                                        : `undefined`        :
:                        :                                                        : handling.          :
| template types         | `com.google.template.soy.data.SoyTemplate`,            | the `SoyTemplate`  |
:                        : `com.google.template.soy.data.PartialSoyTemplate`,     : type can only      :
:                        : `com.google.template.soy.data.TemplateValue`           : match fully bound  :
:                        :                                                        : template types. To :
:                        :                                                        : accept a template  :
:                        :                                                        : type as a          :
:                        :                                                        : parameter you must :
:                        :                                                        : use                :
:                        :                                                        : `TemplateValue`    :

\* If the Soy type is nullish (e.g. `int|null`, `bool|undefined`), the primitive
Java type is not allowed; use the boxed reference type instead. See
[Nullish types](#nullish).

### Nullish types {#nullish}

How `null` and `undefined` map to Java depends on whether they are combined with
another Soy type:

*   **Single-type nullish unions (`T|null`, `T|undefined`,
    `T|null|undefined`):** Map to the same Java type as `T` in the table above,
    except primitive Java types (`int`, `long`, `double`, `float`, `boolean`)
    are disallowed — use their boxed reference types instead (for example,
    `int|null` and `int|undefined` map to `java.lang.Integer` or
    `java.lang.Long`, while `string|null` and `string|undefined` map to
    `java.lang.String` and `MyProto|null` maps to `MyProto`).
    *   **Parameters:** With a typed Java parameter (e.g. `String`, `Integer`,
        `MyProto`), both Soy `null` and Soy `undefined` are passed as Java
        `null`.
    *   **Returns:** Returning Java `null` produces Soy `null` for `T|null` and
        `T|null|undefined`, and produces Soy `undefined` for `T|undefined`
        (including `Future<T>` / `ListenableFuture<T>` returns).
    *   **Distinguishing `null` and `undefined` with `SoyValue`:** For top-level
        `T|undefined` and `T|null|undefined` parameters and return values
        (including `Future<SoyValue>` / `ListenableFuture<SoyValue>` returns),
        `com.google.template.soy.data.SoyValue` is also allowed when the Java
        implementation needs to distinguish `undefined` from `null` (for
        example, on `T|null|undefined`). This applies only at the top level, not
        to collection element or map value types (such as `list<T|undefined>` or
        `map<K, V|undefined>`).
*   **Multi-type nullish unions (e.g. `string|int|null`, `string|int|undefined`)
    and `any`:** Map to `java.lang.Object` or
    `com.google.template.soy.data.SoyValue`.
*   **Standalone `null` and `undefined` (not unioned with a non-nullish type):**
    Standalone `null` maps to `java.lang.Object` or
    `com.google.template.soy.data.SoyValue`. Standalone `undefined` and
    `null|undefined` require `com.google.template.soy.data.SoyValue`.

Whenever an extern uses `java.lang.Object` or
`com.google.template.soy.data.SoyValue`:

*   **Parameters:** Soy `null` is passed as Java `null`, and Soy `undefined` is
    passed as `UndefinedData.INSTANCE`.
*   **Returns:** `UndefinedData.INSTANCE` produces Soy `undefined`. Java `null`
    (and `NullData.INSTANCE`) produces Soy `undefined` when the Soy return type
    includes `undefined` and not `null` (e.g. `T|undefined`,
    `string|int|undefined`, `undefined`), and produces Soy `null` otherwise
    (e.g. `T|null|undefined`, `any`, `null`).

### Asynchronous Java implementations

In addition to the allowed types above, an extern may return a Java `Future`
wrapping any of the above types. The `return` attribute of `{javaimpl}` must be
in the form `FutureType<DataType>`, for example
`java.util.concurrent.Future<java.lang.String>`. `FutureType` must be one of
`java.util.concurrent.Future` or
`com.google.common.util.concurrent.ListenableFuture`.

Note that the parameters passed to an extern are always non-Future values.

### Implicit Java Parameters

Some values passed to the Java implementation of an extern function come from
the rendering context rather than from values explicitly passed from the
template. Such values are called implicit parameters. Implicit parameters must
appear at the end of the Java implementation parameter list, after all normal
parameters.

The following implicit parameter types are supported:

Java type                          | Notes
---------------------------------- | --------------------------
`com.google.template.soy.data.Dir` | The global bidi direction.
`com.ibm.icu.util.ULocale`         | The end user's locale.

## Auto Externs {#autoimpl}

With auto externs it is possible to implement an extern entirely with Soy
commands, without any external JavaScript or Java implementation libraries. To
write an auto extern, omit the `{jsimpl}` and `{javaimpl}` commands and instead
add an `{autoimpl}` command.

```soy
{export extern firstAutoExtern: () => string}
  {autoimpl}
    {return 'hello world' /}
  {/autoimpl}
{/extern}
```

The children of the `{autoimpl}` command are executed sequentially, just like
the statements in the body of a function. Soy supports a few special commands
inside `{autoimpl}` that are necessary to match the imperative semantics of
functions:

| Command                     | Description                                   |
| --------------------------- | --------------------------------------------- |
| `{return $val /}`           | Returns a value from the extern. Every path   |
:                             : through an auto extern must end with a return :
:                             : statement, unless it loops forever. The Soy   :
:                             : compiler fails if dead code is detected.      :
| `{assign $val = new val /}` | Reassigns a let or param.                     |
| `{eval sideEffect($val)}`   | An arbitrary expression statement; typically  |
:                             : for calling mutating methods on objects.      :
| `{while $cond}...{/while}`  | A standard while statement.                   |
| `{break /}`                 | A break statement, for use within `for` or    |
:                             : `while`.                                      :
| `{continue /}`              | A continue statement, for use within `for` or |
:                             : `while`.                                      :

Within auto externs lets are reassignable and certain mutable data types are
available, for example [`mutable_list`](../reference/types.md#mutable_list).

Most Soy commands, like `for`, `if`, and `switch` are supported within auto
externs. Expressions within auto externs can call other externs, whether they
are auto or not.

Soy constructs that are NOT supported within auto externs typically relate to
producing markup. Auto externs cannot produce any
[sanitized content](../reference/types.md#sanitized_types).

*   Print commands, e.g. `{$expr}`
*   Calling templates, both `{call}` and short form calls within expressions
*   Messages -- `{msg}` etc
