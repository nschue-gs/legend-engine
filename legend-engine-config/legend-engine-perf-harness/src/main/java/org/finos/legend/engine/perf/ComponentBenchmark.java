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

import java.util.Collections;
import java.util.concurrent.TimeUnit;
import org.eclipse.collections.api.factory.Lists;
import org.eclipse.collections.api.factory.Maps;
import org.finos.legend.engine.plan.execution.nodes.helpers.freemarker.FreeMarkerExecutor;
import org.finos.legend.engine.plan.execution.nodes.state.ExecutionState;
import org.finos.legend.engine.plan.execution.result.ConstantResult;
import org.finos.legend.engine.plan.execution.result.serialization.ExecutionResultObjectMapperFactory;
import org.finos.legend.engine.shared.core.ObjectMapperFactory;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

/**
 * Attributes the ~1.03 MB / ~690 µs fixed per-execution cost to individual suspects.
 *
 * <p>JMH's stack profiler samples every thread, so on this workload the benchmark thread's own frames
 * were buried under idle pool threads and H2's accept loop. Measuring each suspect directly is both
 * more reliable and produces a number that can be compared against the floor.
 *
 * <p>Each benchmark isolates one finding from {@code PERF-REVIEW.md}:
 * <ul>
 *   <li>{@link #freeMarkerProcess} — F2. Re-parses the plan's macro library plus the SQL on every call.</li>
 *   <li>{@link #executionResultObjectMapper} — F11. Built once per serializer, so once per request.</li>
 *   <li>{@link #protocolObjectMapper} — F4 and F6. Registers every protocol subtype from all
 *       registered extensions; called per graph-fetch node and per plan deserialization.</li>
 * </ul>
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(value = 3, jvmArgsAppend = {"-Xms2g", "-Xmx2g", "-XX:+UseG1GC"})
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
public class ComponentBenchmark
{
    /**
     * The five macros a baseline relational plan emits, measured at 1,288 characters total. Taken from
     * {@code core_relational/relational/executionPlan/tests/executionPlanTest.pure:57-64}, which asserts
     * this exact list against a generated plan's {@code processingTemplateFunctions}.
     */
    private static final String[] TEMPLATE_FUNCTIONS = {
        "<#function collectionSize collection> <#return collection?size?c> </#function>",
        "<#function equalEnumOperationSelector enumVal inDyna equalDyna><#assign enumList = enumVal?split(\",\")><#if enumList?size = 1><#return equalDyna><#else><#return inDyna></#if></#function>",
        "<#function optionalVarPlaceHolderOperationSelector optionalParameter trueClause falseClause><#if optionalParameter?has_content || optionalParameter?is_string><#return trueClause><#else><#return falseClause></#if></#function>",
        "<#function renderCollection collection separator prefix suffix replacementMap defaultValue><#if collection?size == 0><#return defaultValue></#if><#assign newCollection = collection><#list replacementMap as oldValue, newValue>   <#assign newCollection = collection?map(ele -> ele?replace(oldValue, newValue))></#list><#return prefix + newCollection?join(suffix + separator + prefix) + suffix></#function>",
        "<#function varPlaceHolderToString optionalParameter prefix suffix replacementMap defaultValue><#if optionalParameter?is_enumerable && !optionalParameter?has_content><#return defaultValue><#else><#assign newParam = optionalParameter><#list replacementMap as oldValue, newValue>   <#assign newParam = newParam?replace(oldValue, newValue)></#list><#return prefix + newParam + suffix></#if></#function>"
    };

    private static final String SQL_TEMPLATE =
            "select \"root\".AGE as \"Age\", \"root\".FIRST_NAME as \"First Name\", "
                    + "\"root\".LAST_NAME as \"Last Name\" from MAIN_SCHEMA.PERSON_TABLE as \"root\"";

    private ExecutionState executionState;

    @Setup(Level.Trial)
    public void setUp()
    {
        this.executionState = new ExecutionState(
                Maps.mutable.empty(),
                Lists.mutable.with(TEMPLATE_FUNCTIONS),
                Lists.mutable.empty(),
                false,
                null,
                null,
                false);
        // Mirrors what PlanExecutor.setUpState installs on every request.
        this.executionState.addResult("userId", new ConstantResult("anonymous"));
        this.executionState.addResult("execID", new ConstantResult("bench"));
        this.executionState.addResult("referer", new ConstantResult(""));
    }

    /** F2 — invoked twice per SQL execution node, once for the query and once for the comment. */
    @Benchmark
    public void freeMarkerProcess(Blackhole blackhole)
    {
        blackhole.consume(FreeMarkerExecutor.process(SQL_TEMPLATE, this.executionState, "H2", "GMT"));
    }

    /** F11 — one per result serializer, so one per request on the response path. */
    @Benchmark
    public void executionResultObjectMapper(Blackhole blackhole)
    {
        blackhole.consume(ExecutionResultObjectMapperFactory.getNewObjectMapper());
    }

    /** F4 and F6 — registers every protocol subtype from all registered PureProtocolExtensions. */
    @Benchmark
    public void protocolObjectMapper(Blackhole blackhole)
    {
        blackhole.consume(ObjectMapperFactory.getNewStandardObjectMapperWithPureProtocolExtensionSupports());
    }

    /** Control: a bare Jackson mapper, to separate Jackson's own construction from Legend's additions. */
    @Benchmark
    public void bareObjectMapper(Blackhole blackhole)
    {
        blackhole.consume(ObjectMapperFactory.getNewStandardObjectMapper());
    }

    /** Control: proves the empty-collection helpers used above are not themselves being measured. */
    @Benchmark
    public void baseline(Blackhole blackhole)
    {
        blackhole.consume(Collections.emptyList());
    }
}
