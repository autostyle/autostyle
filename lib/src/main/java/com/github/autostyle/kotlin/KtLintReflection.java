/*
 * Copyright 2016 DiffPlug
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
package com.github.autostyle.kotlin;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;

final class KtLintReflection {
  private final ClassLoader classLoader;

  KtLintReflection(ClassLoader classLoader) {
    this.classLoader = classLoader;
  }

  Object companionValue(Class<?> type, String getter) throws ReflectiveOperationException {
    Object companion = type.getField("Companion").get(null);
    return companion.getClass().getMethod(getter).invoke(companion);
  }

  Object editorConfigOverride(Class<?> override, String emptyGetter, Map<String, String> options,
      ThrowingPropertyLookup findProperty) throws ReflectiveOperationException {
    if (options.isEmpty()) {
      return companionValue(override, emptyGetter);
    }
    Class<?> pair = classLoader.loadClass("kotlin.Pair");
    Constructor<?> pairConstructor = pair.getConstructor(Object.class, Object.class);
    Object pairs = Array.newInstance(pair, options.size());
    int index = 0;
    for (Map.Entry<String, String> entry : options.entrySet()) {
      Array.set(pairs, index++, pairConstructor.newInstance(findProperty.find(entry.getKey()), entry.getValue()));
    }
    Object companion = override.getField("Companion").get(null);
    return companion.getClass().getMethod("from", pairs.getClass()).invoke(companion, pairs);
  }

  Object formatCallback(Class<?> function2, String lintErrorClassName) throws ReflectiveOperationException {
    LintError error = new LintError(classLoader.loadClass(lintErrorClassName));
    return Proxy.newProxyInstance(classLoader, new Class<?>[]{function2}, (proxy, method, args) -> {
      if (!(Boolean) args[1]) {
        throw error.diagnostic(args[0]);
      }
      return null;
    });
  }

  static Object invoke(Method method, Object target, Object... args) throws Throwable {
    try {
      return method.invoke(target, args);
    } catch (InvocationTargetException e) {
      throw e.getCause();
    }
  }

  interface ThrowingPropertyLookup {
    Object find(String name) throws ReflectiveOperationException;
  }

  static final class LintError {
    private final Method detail;
    private final Method line;
    private final Method column;

    LintError(Class<?> type) throws NoSuchMethodException {
      detail = type.getMethod("getDetail");
      line = type.getMethod("getLine");
      column = type.getMethod("getCol");
    }

    AssertionError diagnostic(Object error) throws ReflectiveOperationException {
      return new AssertionError("Error on line: " + line.invoke(error) + ", column: " + column.invoke(error)
          + "\n" + detail.invoke(error));
    }
  }
}
