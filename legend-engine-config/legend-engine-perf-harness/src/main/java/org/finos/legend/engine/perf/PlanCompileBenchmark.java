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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;
import org.eclipse.collections.api.factory.Maps;
import org.finos.legend.engine.plan.execution.PlanExecutor;
import org.finos.legend.engine.plan.execution.nodes.helpers.platform.JavaHelper;
import org.finos.legend.engine.plan.execution.nodes.state.ExecutionState;
import org.finos.legend.engine.protocol.pure.v1.model.executionPlan.SingleExecutionPlan;
import org.finos.legend.engine.shared.core.identity.Identity;
import org.finos.legend.engine.shared.javaCompiler.EngineJavaCompiler;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

/**
 * Measures {@code PlanExecutor.possiblyCompilePlan}'s real cost — finding F1 in {@code PERF-REVIEW.md},
 * which the relational TDS fixture cannot exercise because it carries no embedded Java at all.
 *
 * <p>Two committed cross-store graph-fetch fixtures make this a natural experiment. The
 * {@code withSourceCode} plan carries 19 classes as source only; the {@code withByteCode} plan carries
 * 31 classes with bytecode already attached. {@code JavaHelper.compileJavaClasses} javac-compiles the
 * former and merely {@code load}s the latter, so the difference isolates javac from classloading.
 *
 * <p>Three benchmarks separate the claims F1 actually makes:
 * <ul>
 *   <li>{@link #compileWarmPlan} reuses one plan object, so after the first invocation the compiler has
 *       written bytecode back into it. This is the deployed-service (route b) steady state, where F1
 *       predicts a rebuilt {@code EngineJavaCompiler} and {@code MemoryClassLoader} on every request
 *       even though javac no longer runs.</li>
 *   <li>{@link #compileFreshPlan} deserializes a new plan per invocation, so javac runs every time.
 *       This is the interactive (route a) case.</li>
 *   <li>{@link #deserializeOnly} is the control: subtract it from {@code compileFreshPlan} to get the
 *       compilation cost without the plan-parsing cost.</li>
 * </ul>
 *
 * <p>Fixtures are read from the repository rather than copied here, so they cannot drift from the
 * originals. Override the repository root with {@code -Dlegend.repo.root=/path/to/legend-engine}.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(value = 3, jvmArgsAppend = {"-Xms2g", "-Xmx2g", "-XX:+UseG1GC"})
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
public class PlanCompileBenchmark
{
    private static final String FIXTURE_DIR =
            "legend-engine-xts-relationalStore/legend-engine-xt-relationalStore-execution/"
                    + "legend-engine-xt-relationalStore-executionPlan/src/test/resources/org/finos/legend/"
                    + "engine/plan/execution/stores/relational/test/full/graphFetch/crossStore";

    @Param({"withSourceCode", "withByteCode"})
    public String fixture;

    private static final Method POSSIBLY_COMPILE_PLAN;

    static
    {
        try
        {
            POSSIBLY_COMPILE_PLAN = PlanExecutor.class.getDeclaredMethod(
                    "possiblyCompilePlan", SingleExecutionPlan.class, ExecutionState.class, Identity.class);
            POSSIBLY_COMPILE_PLAN.setAccessible(true);
        }
        catch (NoSuchMethodException e)
        {
            throw new ExceptionInInitializerError(e);
        }
    }

    private String planJson;
    private SingleExecutionPlan warmPlan;
    private PlanExecutor sharedExecutor;

    @Setup(Level.Trial)
    public void setUp()
    {
        Path root = Paths.get(System.getProperty("legend.repo.root", "."));
        Path planPath = root.resolve(FIXTURE_DIR).resolve(this.fixture).resolve("plan1.json");
        if (!Files.exists(planPath))
        {
            throw new IllegalStateException("fixture not found: " + planPath.toAbsolutePath()
                    + " (set -Dlegend.repo.root to the legend-engine checkout)");
        }
        try
        {
            this.planJson = new String(Files.readAllBytes(planPath), StandardCharsets.UTF_8);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }

        // Compile once so the warm plan carries bytecode for every subsequent invocation, matching a
        // long-lived AbstractServicePlanExecutor whose plan field is reused across requests.
        this.warmPlan = parse();
        compile(this.warmPlan);
        this.sharedExecutor = PlanExecutor.newPlanExecutorWithAvailableStoreExecutors(true);
    }

    @Benchmark
    public void compileWarmPlan(Blackhole blackhole)
    {
        blackhole.consume(compile(this.warmPlan));
    }

    @Benchmark
    public void compileFreshPlan(Blackhole blackhole)
    {
        blackhole.consume(compile(parse()));
    }

    @Benchmark
    public void deserializeOnly(Blackhole blackhole)
    {
        blackhole.consume(parse());
    }

    /**
     * The path a request actually takes, with a {@link PlanExecutor} reused across invocations exactly
     * as a server reuses one. Measures whether {@code possiblyCompilePlan}'s cache fires; without it
     * this costs the same as {@link #compileWarmPlan}.
     *
     * <p>Reflection is used because {@code possiblyCompilePlan} is private. Driving it through
     * {@code execute} instead would need live cross-store databases and would bury the signal under
     * query time, and the reflective call overhead is a constant shared with the uncached arm below.
     */
    @Benchmark
    public void executorCompileCached(Blackhole blackhole) throws Exception
    {
        blackhole.consume(POSSIBLY_COMPILE_PLAN.invoke(
                this.sharedExecutor, this.warmPlan, newState(this.sharedExecutor), Identity.getAnonymousIdentity()));
    }

    /** Control: a fresh executor per invocation, so the cache is always cold. */
    @Benchmark
    public void executorCompileUncached(Blackhole blackhole) throws Exception
    {
        PlanExecutor executor = PlanExecutor.newPlanExecutorWithAvailableStoreExecutors(true);
        blackhole.consume(POSSIBLY_COMPILE_PLAN.invoke(
                executor, this.warmPlan, newState(executor), Identity.getAnonymousIdentity()));
    }

    private ExecutionState newState(PlanExecutor executor)
    {
        return executor.buildDefaultExecutionState(this.warmPlan, Maps.mutable.empty());
    }

    private SingleExecutionPlan parse()
    {
        return (SingleExecutionPlan) PlanExecutor.readExecutionPlan(this.planJson);
    }

    private EngineJavaCompiler compile(SingleExecutionPlan plan)
    {
        try
        {
            return JavaHelper.compilePlan(plan, Identity.getAnonymousIdentity());
        }
        catch (Exception e)
        {
            throw new RuntimeException(e);
        }
    }
}
