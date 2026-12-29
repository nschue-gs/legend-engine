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

package org.finos.legend.engine.language.pure.compiler.toPureGraph;

import org.eclipse.collections.api.factory.Lists;
import org.eclipse.collections.api.list.MutableList;
import org.finos.legend.engine.protocol.pure.m3.SourceInformation;
import org.finos.legend.engine.shared.core.operational.errorManagement.EngineException;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class TestImportSearch
{
    private final PureModel model = PureModel.getCorePureModel();
    private final CompileContext context = this.model.getContext();

    @Test
    public void testThrowingResolverIsNotUsedToSearchImports()
    {
        MutableList<String> paths = Lists.mutable.empty();
        EngineException e = Assertions.assertThrows(EngineException.class, () -> this.context.resolve("NoSuchClass", SourceInformation.getUnknownSourceInformation(), path ->
        {
            paths.add(path);
            return this.model.getClass(path, SourceInformation.getUnknownSourceInformation());
        }, this.model::getClass_safe));
        Assertions.assertEquals("Can't find class 'NoSuchClass'", e.getMessage());
        Assertions.assertEquals(Lists.mutable.with("NoSuchClass"), paths);
    }

    @Test
    public void testResolveFromImports()
    {
        Assertions.assertSame(this.model.getType("meta::pure::metamodel::type::Class"), this.context.resolveType("Class"));
        Assertions.assertSame(this.model.getClass("meta::pure::metamodel::type::Class"), this.context.resolveClass("Class"));
        Assertions.assertSame(this.model.getProfile("meta::pure::profiles::doc"), this.context.resolveProfile("doc"));
    }

    @Test
    public void testErrorsForMissingElements()
    {
        Assertions.assertEquals("Can't find type 'NoSuchType'", Assertions.assertThrows(EngineException.class, () -> this.context.resolveType("NoSuchType")).getMessage());
        Assertions.assertEquals("Can't find class 'NoSuchClass'", Assertions.assertThrows(EngineException.class, () -> this.context.resolveClass("NoSuchClass")).getMessage());
        Assertions.assertEquals("Can't find class 'String'", Assertions.assertThrows(EngineException.class, () -> this.context.resolveClass("String")).getMessage());
        Assertions.assertEquals("Can't find the profile 'NoSuchProfile'", Assertions.assertThrows(EngineException.class, () -> this.context.resolveProfile("NoSuchProfile")).getMessage());
    }
}
