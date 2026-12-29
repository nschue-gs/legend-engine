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
import org.finos.legend.engine.language.pure.compiler.Compiler;
import org.finos.legend.engine.language.pure.compiler.MetadataWrapper;
import org.finos.legend.engine.language.pure.grammar.from.PureGrammarParser;
import org.finos.legend.engine.shared.core.deployment.DeploymentMode;
import org.finos.legend.engine.shared.core.identity.Identity;
import org.finos.legend.pure.generated.Package_Impl;
import org.finos.legend.pure.m3.navigation.M3Paths;
import org.finos.legend.pure.runtime.java.compiled.metadata.Metadata;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

public class TestMissingMetadataLookups
{
    @Test
    public void testMissingElementsAreNotLookedUpInTheMetadata()
    {
        MutableList<Object> failedLookups = Lists.mutable.empty();
        Metadata recording = (Metadata) Proxy.newProxyInstance(Metadata.class.getClassLoader(), new java.lang.Class<?>[] {Metadata.class}, (proxy, method, args) ->
        {
            try
            {
                return method.invoke(PureModel.METADATA_LAZY, args);
            }
            catch (InvocationTargetException e)
            {
                failedLookups.add(args[args.length - 1]);
                throw e.getCause();
            }
        });
        PureModel model = Compiler.compile(PureGrammarParser.newInstance().parseModel("Class test::A { name: String[1]; }"), DeploymentMode.TEST, Identity.getAnonymousIdentity().getName(), "", new MetadataWrapper(new Package_Impl(M3Paths.Root)._name(M3Paths.Root), recording));

        Assertions.assertNull(model.getType_safe("test::Missing"));
        Assertions.assertNull(model.getProfile_safe("test::MissingProfile"));
        Assertions.assertNull(model.getGraphFunctions("test::missing__String_1_"));
        Assertions.assertNotNull(model.getType_safe("meta::pure::metamodel::type::Class"));
        Assertions.assertNotNull(model.getProfile_safe("meta::pure::profiles::doc"));
        Assertions.assertEquals(Lists.mutable.empty(), failedLookups);
    }

    @Test
    public void testIsKnownToBeMissingAgreesWithLookup()
    {
        MetadataWrapper wrapper = new MetadataWrapper(new Package_Impl(M3Paths.Root)._name(M3Paths.Root), PureModel.METADATA_LAZY);
        Lists.mutable.with("meta::pure::metamodel::type::Class", "Root::meta::pure::metamodel::type::Class", "String", "meta::pure", "meta::pure::profiles::doc", "Root", "::", "", "test::Missing", "Root::test::Missing", "Missing", "test::M~Unit", "meta::pure::metamodel::type::Class.name", "test:Missing").forEach(id ->
        {
            boolean found;
            try
            {
                found = wrapper.getMetadata(M3Paths.Class, id) != null;
            }
            catch (RuntimeException e)
            {
                found = false;
            }
            Assertions.assertFalse(found && wrapper.isKnownToBeMissing(id), id);
        });
        Assertions.assertTrue(wrapper.isKnownToBeMissing("test::Missing"));
        Assertions.assertTrue(wrapper.isKnownToBeMissing("Root::test::Missing"));
        Assertions.assertFalse(wrapper.isKnownToBeMissing("test::M~Unit"));
    }
}
