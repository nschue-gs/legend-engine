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

package org.finos.legend.engine.plan.execution.stores.relational.connection.manager.strategic;

import org.eclipse.collections.api.factory.Lists;
import org.eclipse.collections.api.list.MutableList;
import org.eclipse.collections.impl.utility.Iterate;
import org.eclipse.collections.impl.utility.ListIterate;
import org.finos.legend.engine.protocol.pure.v1.model.packageableElement.store.relational.connection.specification.DatasourceSpecification;
import org.finos.legend.engine.protocol.pure.v1.model.packageableElement.store.relational.connection.specification.DatasourceSpecificationVisitor;

import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicReference;

public class DataSourceIdentifiersCaseSensitiveVisitor implements DatasourceSpecificationVisitor<Boolean>
{
    private static final AtomicReference<MutableList<StrategicConnectionExtension>> EXTENSIONS = new AtomicReference<>();

    public Boolean visit(DatasourceSpecification datasourceSpecification)
    {
        return ListIterate
                .collect(strategicConnectionExtensions(), extension -> extension.getIdentifiersCaseSensitivity(datasourceSpecification))
                .select(Objects::nonNull)
                .getFirstOptional()
                .orElse(null);
    }

    /**
     * Registered extensions, discovered once.
     *
     * <p>This visitor is created for every {@code RelationalResult} (via {@code DatabaseIdentifiersCaseSensitiveVisitor}),
     * and each visit did a {@code ServiceLoader.load} plus a full iteration, instantiating every provider reflectively.
     * The set of registered extensions cannot change while the process runs.
     */
    private static MutableList<StrategicConnectionExtension> strategicConnectionExtensions()
    {
        return EXTENSIONS.updateAndGet(existing -> existing != null
                ? existing
                : Iterate.addAllTo(ServiceLoader.load(StrategicConnectionExtension.class), Lists.mutable.empty()));
    }
}
