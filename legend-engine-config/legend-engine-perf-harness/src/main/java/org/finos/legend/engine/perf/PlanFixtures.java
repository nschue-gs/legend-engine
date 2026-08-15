// Copyright 2026 Goldman Sachs
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package org.finos.legend.engine.perf;

import org.finos.legend.engine.plan.execution.PlanExecutor;
import org.finos.legend.engine.protocol.pure.v1.model.executionPlan.SingleExecutionPlan;

/**
 * Builds self-contained relational execution plans backed by a local H2 database seeded with a
 * caller-chosen number of rows.
 *
 * <p>The shape mirrors the committed fixture at
 * {@code legend-engine-xts-service/legend-engine-language-pure-dsl-service-execution/src/test/resources/plans/org/finos/service/SimpleRelationalService.json}
 * — a {@code relationalTdsInstantiation} over a single {@code sql} node — but the row count is a
 * parameter so benchmarks can sweep it across orders of magnitude. The committed fixture seeds
 * exactly one row, which is useless for measuring anything that scales per row.
 */
public final class PlanFixtures
{
    private PlanFixtures()
    {
    }

    /**
     * H2 accepts a recursive CTE in an INSERT, which seeds N rows in one statement. Generating N
     * literal INSERTs instead would make plan JSON size grow with the row count and pollute the
     * very measurements the row count exists to isolate.
     */
    private static String seedSql(int rowCount)
    {
        return "insert into MAIN_SCHEMA.PERSON_TABLE(AGE, FIRST_NAME, LAST_NAME) "
                + "select X, concat('first_', X), concat('last_', X) from system_range(1, " + rowCount + ");";
    }

    public static String relationalTdsPlanJson(int rowCount)
    {
        return "{\n"
                + "  \"_type\": \"simple\",\n"
                + "  \"authDependent\": false,\n"
                + "  \"serializer\": {\"name\": \"pure\", \"version\": \"vX_X_X\"},\n"
                + "  \"templateFunctions\": [\n"
                + "    \"<#function renderCollection collection separator prefix suffix replacementMap defaultValue><#if collection?size == 0><#return defaultValue></#if><#assign newCollection = collection><#list replacementMap as oldValue, newValue>   <#assign newCollection = collection?map(ele -> ele?replace(oldValue, newValue))></#list><#return prefix + newCollection?join(suffix + separator + prefix) + suffix></#function>\",\n"
                + "    \"<#function collectionSize collection> <#return collection?size?c> </#function>\"\n"
                + "  ],\n"
                + "  \"rootExecutionNode\": {\n"
                + "    \"_type\": \"relationalTdsInstantiation\",\n"
                + "    \"resultType\": {\n"
                + "      \"_type\": \"tds\",\n"
                + "      \"tdsColumns\": [\n"
                + "        {\"enumMapping\": {}, \"name\": \"Age\", \"relationalType\": \"INTEGER\", \"type\": \"Integer\"},\n"
                + "        {\"enumMapping\": {}, \"name\": \"First Name\", \"relationalType\": \"VARCHAR(100)\", \"type\": \"String\"},\n"
                + "        {\"enumMapping\": {}, \"name\": \"Last Name\", \"relationalType\": \"VARCHAR(100)\", \"type\": \"String\"}\n"
                + "      ]\n"
                + "    },\n"
                + "    \"executionNodes\": [\n"
                + "      {\n"
                + "        \"_type\": \"sql\",\n"
                + "        \"connection\": {\n"
                + "          \"_type\": \"RelationalDatabaseConnection\",\n"
                + "          \"authenticationStrategy\": {\"_type\": \"test\"},\n"
                + "          \"datasourceSpecification\": {\n"
                + "            \"_type\": \"h2Local\",\n"
                + "            \"testDataSetupSqls\": [\n"
                + "              \"drop schema if exists MAIN_SCHEMA cascade;\",\n"
                + "              \"create schema MAIN_SCHEMA;\",\n"
                + "              \"create table MAIN_SCHEMA.PERSON_TABLE(AGE INT, FIRST_NAME VARCHAR(100), LAST_NAME VARCHAR(100));\",\n"
                + "              \"" + seedSql(rowCount) + "\"\n"
                + "            ]\n"
                + "          },\n"
                + "          \"element\": \"store::MyDatabase\",\n"
                + "          \"postProcessorWithParameter\": [],\n"
                + "          \"postProcessors\": [],\n"
                + "          \"type\": \"H2\"\n"
                + "        },\n"
                + "        \"executionNodes\": [],\n"
                + "        \"resultColumns\": [\n"
                + "          {\"dataType\": \"INTEGER\", \"label\": \"\\\"Age\\\"\"},\n"
                + "          {\"dataType\": \"VARCHAR(100)\", \"label\": \"\\\"First Name\\\"\"},\n"
                + "          {\"dataType\": \"VARCHAR(100)\", \"label\": \"\\\"Last Name\\\"\"}\n"
                + "        ],\n"
                + "        \"resultType\": {\"_type\": \"dataType\", \"dataType\": \"meta::pure::metamodel::type::Any\"},\n"
                + "        \"sqlQuery\": \"select \\\"root\\\".AGE as \\\"Age\\\", \\\"root\\\".FIRST_NAME as \\\"First Name\\\", \\\"root\\\".LAST_NAME as \\\"Last Name\\\" from MAIN_SCHEMA.PERSON_TABLE as \\\"root\\\"\"\n"
                + "      }\n"
                + "    ]\n"
                + "  }\n"
                + "}";
    }

    public static SingleExecutionPlan relationalTdsPlan(int rowCount)
    {
        return (SingleExecutionPlan) PlanExecutor.readExecutionPlan(relationalTdsPlanJson(rowCount));
    }
}
