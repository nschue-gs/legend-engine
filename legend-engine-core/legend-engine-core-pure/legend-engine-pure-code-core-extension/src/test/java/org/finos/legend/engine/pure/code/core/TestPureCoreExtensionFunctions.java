//  Copyright 2026 Goldman Sachs
//
//  Licensed under the Apache License, Version 2.0 (the "License");
//  you may not use this file except in compliance with the License.
//  You may obtain a copy of the License at
//
//       http://www.apache.org/licenses/LICENSE-2.0
//
//  Unless required by applicable law or agreed to in writing, software
//  distributed under the License is distributed on an "AS IS" BASIS,
//  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
//  See the License for the specific language governing permissions and
//  limitations under the License.

package org.finos.legend.engine.pure.code.core;

import org.eclipse.collections.api.RichIterable;
import org.eclipse.collections.impl.factory.Lists;
import org.finos.legend.pure.generated.Root_meta_pure_extension_Extension;
import org.finos.legend.pure.m3.execution.ExecutionSupport;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;

public class TestPureCoreExtensionFunctions
{
    private static int singleCalls;
    private static int listCalls;

    private static Root_meta_pure_extension_Extension newExtension()
    {
        return (Root_meta_pure_extension_Extension) Proxy.newProxyInstance(
                TestPureCoreExtensionFunctions.class.getClassLoader(),
                new Class<?>[]{Root_meta_pure_extension_Extension.class},
                (proxy, method, args) -> "toString".equals(method.getName()) ? "extension" : null);
    }

    public static Root_meta_pure_extension_Extension Root_test_single(ExecutionSupport es)
    {
        singleCalls++;
        return newExtension();
    }

    public static List<Root_meta_pure_extension_Extension> Root_test_list(ExecutionSupport es)
    {
        listCalls++;
        return Lists.mutable.with(newExtension(), newExtension());
    }

    @BeforeEach
    public void reset()
    {
        singleCalls = 0;
        listCalls = 0;
    }

    @Test
    public void singleExtensionFunctionIsInvokedOnce() throws Exception
    {
        RichIterable<? extends Root_meta_pure_extension_Extension> result = PureCoreExtensionFunctions.invoke(
                TestPureCoreExtensionFunctions.class.getMethod("Root_test_single", ExecutionSupport.class), null);
        Assertions.assertEquals(1, result.size());
        Assertions.assertEquals(1, singleCalls);
    }

    @Test
    public void listExtensionFunctionIsInvokedOnce() throws Exception
    {
        RichIterable<? extends Root_meta_pure_extension_Extension> result = PureCoreExtensionFunctions.invoke(
                TestPureCoreExtensionFunctions.class.getMethod("Root_test_list", ExecutionSupport.class), null);
        Assertions.assertEquals(2, result.size());
        Assertions.assertEquals(1, listCalls);
    }
}
