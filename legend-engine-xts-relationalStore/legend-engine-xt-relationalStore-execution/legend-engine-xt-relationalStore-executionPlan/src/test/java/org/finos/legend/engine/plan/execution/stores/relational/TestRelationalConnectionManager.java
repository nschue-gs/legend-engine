//  Copyright 2022 Goldman Sachs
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

package org.finos.legend.engine.plan.execution.stores.relational;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.eclipse.collections.api.block.function.Function2;
import org.eclipse.collections.api.factory.Lists;
import org.finos.legend.engine.authentication.DatabaseAuthenticationFlow;
import org.finos.legend.engine.authentication.credential.CredentialSupplier;
import org.finos.legend.engine.authentication.provider.DatabaseAuthenticationFlowProvider;
import org.finos.legend.engine.authentication.provider.DatabaseAuthenticationFlowProviderConfiguration;
import org.finos.legend.engine.plan.execution.stores.StoreExecutionState;
import org.finos.legend.engine.plan.execution.stores.relational.connection.ConnectionKey;
import org.finos.legend.engine.plan.execution.stores.relational.connection.authentication.AuthenticationStrategy;
import org.finos.legend.engine.plan.execution.stores.relational.connection.authentication.strategy.OAuthProfile;
import org.finos.legend.engine.plan.execution.stores.relational.connection.authentication.strategy.keys.AuthenticationStrategyKey;
import org.finos.legend.engine.plan.execution.stores.relational.connection.ds.DataSourceSpecification;
import org.finos.legend.engine.plan.execution.stores.relational.connection.ds.DataSourceSpecificationKey;
import org.finos.legend.engine.plan.execution.stores.relational.connection.manager.strategic.DataSourceIdentifiersCaseSensitiveVisitor;
import org.finos.legend.engine.plan.execution.stores.relational.connection.manager.strategic.RelationalConnectionManager;
import org.finos.legend.engine.plan.execution.stores.relational.connection.manager.strategic.StrategicConnectionExtension;
import org.finos.legend.engine.protocol.pure.v1.model.packageableElement.store.relational.connection.RelationalDatabaseConnection;
import org.finos.legend.engine.protocol.pure.v1.model.packageableElement.store.relational.connection.authentication.AuthenticationStrategyVisitor;
import org.finos.legend.engine.protocol.pure.v1.model.packageableElement.store.relational.connection.flows.DatabaseAuthenticationFlowKey;
import org.finos.legend.engine.protocol.pure.v1.model.packageableElement.store.relational.connection.specification.DatasourceSpecification;
import org.finos.legend.engine.protocol.pure.v1.model.packageableElement.store.relational.connection.specification.DatasourceSpecificationVisitor;
import org.finos.legend.engine.protocol.pure.v1.model.packageableElement.store.relational.connection.specification.LocalH2DatasourceSpecification;
import org.finos.legend.engine.shared.core.ObjectMapperFactory;
import org.finos.legend.engine.shared.core.identity.Identity;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.Assert.assertFalse;

public class TestRelationalConnectionManager
{
    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    static class NoOpFlowProvider implements DatabaseAuthenticationFlowProvider
    {
        @Override
        public Optional<DatabaseAuthenticationFlow> lookupFlow(RelationalDatabaseConnection connection)
        {
            return Optional.empty();
        }

        @Override
        public Map<DatabaseAuthenticationFlowKey, DatabaseAuthenticationFlow> getFlows()
        {
            return null;
        }

        @Override
        public void configure(DatabaseAuthenticationFlowProviderConfiguration configuration)
        {

        }

        @Override
        public int count()
        {
            return 0;
        }
    }

    @Test
    public void testConnection() throws Exception
    {
        RelationalConnectionManager manager = new RelationalConnectionManager(22, Lists.mutable.empty());
        String connectionStr =
                "{\n" +
                        "  \"_type\": \"RelationalDatabaseConnection\",\n" +
                        "  \"type\": \"H2\",\n" +
                        "  \"authenticationStrategy\" : {\n" +
                        "    \"_type\" : \"test\"\n" +
                        "  },\n" +
                        "  \"datasourceSpecification\" : {\n" +
                        "    \"_type\" : \"h2Local\",\n" +
                        "    \"testDataSetupSqls\" : [\n" +
                        "       \"Drop schema if exists schemaA cascade;\"," +
                        "       \"create schema schemaA;\"," +
                        "       \"Drop table if exists schemaA.firmSet;\"," +
                        "       \"Create Table schemaA.firmSet(id INT, name VARCHAR(200));\"," +
                        "       \"Insert into schemaA.firmSet (id, name) values (1, 'FirmA');\"" +
                        "     ]" +
                        "  }\n" +
                        "}";

        RelationalDatabaseConnection connectionSpec = ObjectMapperFactory.getNewStandardObjectMapperWithPureProtocolExtensionSupports().readValue(connectionStr, RelationalDatabaseConnection.class);
        Identity identity = Identity.makeUnknownIdentity();
        try (Connection connection = manager.getDataSourceSpecification(connectionSpec).getConnectionUsingIdentity(identity, Optional.empty()))
        {
            try (Statement statement = connection.createStatement())
            {
                ResultSet rs = statement.executeQuery("select * from schemaA.firmSet");
                while (rs.next())
                {
                    Assert.assertEquals("FirmA", rs.getString("name"));
                }
            }
        }
    }

    @Test
    public void testResolveEmptyCredentialForUnsupportedFlow() throws JsonProcessingException
    {
        String connectionStr =
                "{\n" +
                        "  \"_type\": \"RelationalDatabaseConnection\",\n" +
                        "  \"type\": \"H2\",\n" +
                        "  \"authenticationStrategy\" : {\n" +
                        "    \"_type\" : \"test\"\n" +
                        "  },\n" +
                        "  \"datasourceSpecification\" : {\n" +
                        "    \"_type\" : \"static\",\n" +
                        "    \"host\" : \"127.0.0.1\",\n" +
                        "    \"port\" : \"111\"\n" +
                        "  }\n" +
                        "}";

        RelationalDatabaseConnection connectionSpec = ObjectMapperFactory.getNewStandardObjectMapperWithPureProtocolExtensionSupports().readValue(connectionStr, RelationalDatabaseConnection.class);
        DatabaseAuthenticationFlowProvider flowProvider = new NoOpFlowProvider();

        Identity identity = Identity.makeUnknownIdentity();
        Optional<CredentialSupplier> credential = RelationalConnectionManager.getCredential(flowProvider, connectionSpec, identity, StoreExecutionState.emptyRuntimeContext());
        assertFalse(credential.isPresent());
    }

    @Test
    public void testConnectionManagerLoadsExtensionsOnce() throws Exception
    {
        try (URLClassLoader withExtension = classLoaderWithTestExtension())
        {
            callWithContextClassLoader(withExtension, () ->
            {
                TestConnectionExtension.INSTANCES.set(0);
                RelationalConnectionManager manager = new RelationalConnectionManager(0, Lists.mutable.empty());
                manager.getDataSourceSpecification(manager.buildTestDatabaseDatasourceSpecification());
                Assert.assertEquals(1, TestConnectionExtension.INSTANCES.get());
                return null;
            });
        }
    }

    @Test
    public void testCaseSensitivityExtensionsAreLoadedOncePerClassLoader() throws Exception
    {
        Callable<Boolean> caseSensitivity = () -> new LocalH2DatasourceSpecification().accept(new DataSourceIdentifiersCaseSensitiveVisitor());
        try (URLClassLoader withExtension = classLoaderWithTestExtension())
        {
            TestConnectionExtension.INSTANCES.set(0);
            Assert.assertNull(caseSensitivity.call());
            Assert.assertEquals(false, callWithContextClassLoader(withExtension, caseSensitivity));
            Assert.assertEquals(false, callWithContextClassLoader(withExtension, caseSensitivity));
            Assert.assertNull(caseSensitivity.call());
            Assert.assertEquals(1, TestConnectionExtension.INSTANCES.get());
        }
    }

    private URLClassLoader classLoaderWithTestExtension() throws Exception
    {
        Path services = this.folder.newFolder("META-INF", "services").toPath();
        Files.write(services.resolve(StrategicConnectionExtension.class.getName()), TestConnectionExtension.class.getName().getBytes(StandardCharsets.UTF_8));
        return new URLClassLoader(new URL[] {this.folder.getRoot().toURI().toURL()}, TestRelationalConnectionManager.class.getClassLoader());
    }

    private static <T> T callWithContextClassLoader(ClassLoader classLoader, Callable<T> callable) throws Exception
    {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(classLoader);
        try
        {
            return callable.call();
        }
        finally
        {
            thread.setContextClassLoader(previous);
        }
    }

    public static class TestConnectionExtension implements StrategicConnectionExtension
    {
        private static final AtomicInteger INSTANCES = new AtomicInteger();

        public TestConnectionExtension()
        {
            INSTANCES.incrementAndGet();
        }

        @Override
        public AuthenticationStrategyVisitor<AuthenticationStrategyKey> getExtraAuthenticationKeyGenerators()
        {
            return strategy -> null;
        }

        @Override
        public AuthenticationStrategyVisitor<AuthenticationStrategy> getExtraAuthenticationStrategyTransformGenerators(List<OAuthProfile> oauthProfiles)
        {
            return strategy -> null;
        }

        @Override
        public Function<RelationalDatabaseConnection, DatasourceSpecificationVisitor<DataSourceSpecificationKey>> getExtraDataSourceSpecificationKeyGenerators(int testDbPort)
        {
            return connection -> specification -> null;
        }

        @Override
        public Function2<RelationalDatabaseConnection, ConnectionKey, DatasourceSpecificationVisitor<DataSourceSpecification>> getExtraDataSourceSpecificationTransformerGenerators(Function<RelationalDatabaseConnection, AuthenticationStrategy> authenticationStrategyProvider)
        {
            return (connection, key) -> specification -> null;
        }

        @Override
        public Boolean getIdentifiersCaseSensitivity(DatasourceSpecification datasourceSpecification)
        {
            return false;
        }
    }
}
