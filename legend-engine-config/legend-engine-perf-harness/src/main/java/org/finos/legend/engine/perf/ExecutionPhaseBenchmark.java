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
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.concurrent.TimeUnit;
import org.eclipse.collections.api.factory.Maps;
import org.finos.legend.engine.plan.execution.PlanExecutor;
import org.finos.legend.engine.plan.execution.result.Result;
import org.finos.legend.engine.plan.execution.result.StreamingResult;
import org.finos.legend.engine.plan.execution.result.serialization.SerializationFormat;
import org.finos.legend.engine.protocol.pure.v1.model.executionPlan.SingleExecutionPlan;
import org.finos.legend.engine.shared.core.identity.Identity;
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
 * Decomposes a plan execution into the part that does not scale with result size and the part that
 * does.
 *
 * <p>The Level 1 baseline showed roughly 1.3 MB allocated per execution independent of row count —
 * at 100 rows that fixed cost is about 96% of all allocation. This benchmark separates it:
 * {@link #executeOnly} runs the plan and builds the {@code Result} (which issues the SQL, since
 * {@code RelationalResult}'s constructor calls {@code executeQuery}) without draining any rows,
 * while {@link #executeAndSerialize} additionally streams every row.
 *
 * <p>The difference between the two at a fixed row count attributes cost to row streaming; the
 * value of {@link #executeOnly} at {@code rowCount = 1} is the fixed per-execution floor itself.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(value = 3, jvmArgsAppend = {"-Xms2g", "-Xmx2g", "-XX:+UseG1GC"})
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
public class ExecutionPhaseBenchmark
{
    /** Low counts on purpose: the intercept, not the slope, is what this benchmark is for. */
    @Param({"1", "100", "1000"})
    public int rowCount;

    private PlanExecutor executor;
    private SingleExecutionPlan plan;

    @Setup(Level.Trial)
    public void setUp()
    {
        this.executor = PlanExecutor.newPlanExecutorWithAvailableStoreExecutors(false);
        this.plan = PlanFixtures.relationalTdsPlan(this.rowCount);
        drain(execute());
    }

    @Benchmark
    public void executeOnly(Blackhole blackhole)
    {
        Result result = execute();
        // Without closing, the pooled connection is never returned and the pool starves mid-run.
        result.close();
        blackhole.consume(result);
    }

    @Benchmark
    public void executeAndSerialize(Blackhole blackhole)
    {
        blackhole.consume(drain(execute()));
    }

    private Result execute()
    {
        return this.executor.execute(this.plan, Maps.mutable.empty(), null, Identity.getAnonymousIdentity());
    }

    private long drain(Result result)
    {
        try
        {
            CountingOutputStream sink = new CountingOutputStream();
            ((StreamingResult) result).stream(sink, SerializationFormat.DEFAULT);
            return sink.count;
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }

    private static final class CountingOutputStream extends OutputStream
    {
        private long count;

        @Override
        public void write(int b)
        {
            this.count++;
        }

        @Override
        public void write(byte[] b, int off, int len)
        {
            this.count += len;
        }
    }
}
