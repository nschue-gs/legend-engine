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
 * Steady-state cost of executing an already-built plan: the per-request path a deployed service
 * takes. The plan object and the H2 pool are built once in {@link Setup} at {@link Level#Trial} so
 * neither plan deserialization nor pool warm-up leaks into the measurement.
 *
 * <p>Results are written to a null sink rather than collected, so what is measured is execution
 * plus serialization and not the cost of retaining the output.
 */
@State(Scope.Benchmark)
@BenchmarkMode({Mode.Throughput, Mode.AverageTime})
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(value = 5, jvmArgsAppend = {"-Xms2g", "-Xmx2g", "-XX:+UseG1GC"})
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
public class PlanExecutionBenchmark
{
    /**
     * Swept across four orders of magnitude. A change that helps at 100 rows and hurts at 1M is a
     * regression, and only the sweep shows it.
     */
    @Param({"100", "10000", "1000000"})
    public int rowCount;

    @Param({"DEFAULT", "PURE", "CSV"})
    public String serializationFormat;

    private PlanExecutor executor;
    private SingleExecutionPlan plan;
    private SerializationFormat format;

    @Setup(Level.Trial)
    public void setUp() throws Exception
    {
        this.executor = PlanExecutor.newPlanExecutorWithAvailableStoreExecutors(false);
        this.plan = PlanFixtures.relationalTdsPlan(this.rowCount);
        this.format = SerializationFormat.valueOf(this.serializationFormat);

        // Force pool creation and the H2 seed before measurement starts.
        drain(this.executor.execute(this.plan, Maps.mutable.empty(), null, Identity.getAnonymousIdentity()), this.format);
    }

    @Benchmark
    public void executeAndSerialize(Blackhole blackhole)
    {
        Result result = this.executor.execute(this.plan, Maps.mutable.empty(), null, Identity.getAnonymousIdentity());
        blackhole.consume(drain(result, this.format));
    }

    private long drain(Result result, SerializationFormat serializationFormat)
    {
        try
        {
            CountingOutputStream sink = new CountingOutputStream();
            ((StreamingResult) result).stream(sink, serializationFormat);
            return sink.count;
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }

    /** Counts bytes without retaining them, so heap pressure from the sink cannot skew the result. */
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
