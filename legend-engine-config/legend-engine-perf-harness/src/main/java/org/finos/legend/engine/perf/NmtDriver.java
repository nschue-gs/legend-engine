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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.eclipse.collections.api.factory.Maps;
import org.finos.legend.engine.plan.execution.PlanExecutor;
import org.finos.legend.engine.plan.execution.result.Result;
import org.finos.legend.engine.plan.execution.result.StreamingResult;
import org.finos.legend.engine.plan.execution.result.serialization.SerializationFormat;
import org.finos.legend.engine.protocol.pure.v1.model.executionPlan.SingleExecutionPlan;
import org.finos.legend.engine.shared.core.identity.Identity;

/**
 * Long-lived driver for Native Memory Tracking measurement, which JMH cannot provide: its forks are
 * short-lived and {@code -prof gc} reports heap allocation only.
 *
 * <p>Coordinates with the caller through marker files so {@code jcmd VM.native_memory baseline} lands
 * after warm-up and {@code summary.diff} after load, with nothing else happening in between:
 *
 * <ol>
 *   <li>warms up, then writes {@code ready} and waits for {@code go}</li>
 *   <li>runs {@code iterations} executions in the requested format</li>
 *   <li>writes {@code done} and waits for {@code stop}</li>
 * </ol>
 *
 * Args: {@code <workDir> <format> <iterations> <rowCount>}
 */
public class NmtDriver
{
    private static final int WARMUP_ITERATIONS = 20;

    public static void main(String[] args) throws Exception
    {
        Path work = Paths.get(args[0]);
        SerializationFormat format = SerializationFormat.valueOf(args[1]);
        int iterations = Integer.parseInt(args[2]);
        int rowCount = Integer.parseInt(args[3]);

        PlanExecutor executor = PlanExecutor.newPlanExecutorWithAvailableStoreExecutors(false);
        SingleExecutionPlan plan = PlanFixtures.relationalTdsPlan(rowCount);

        // Warm up so class loading, pool creation and JIT are not attributed to the measured window.
        for (int i = 0; i < WARMUP_ITERATIONS; i++)
        {
            drain(executor.execute(plan, Maps.mutable.empty(), null, Identity.getAnonymousIdentity()), format);
        }

        signal(work, "ready");
        await(work, "go");

        long start = System.currentTimeMillis();
        for (int i = 0; i < iterations; i++)
        {
            drain(executor.execute(plan, Maps.mutable.empty(), null, Identity.getAnonymousIdentity()), format);
        }
        long elapsed = System.currentTimeMillis() - start;

        System.out.println(format + " x" + iterations + " rows=" + rowCount + " in " + elapsed + " ms");
        signal(work, "done");
        await(work, "stop");
        System.exit(0);
    }

    private static void drain(Result result, SerializationFormat format)
    {
        try
        {
            ((StreamingResult) result).stream(new NullOutputStream(), format);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }

    private static void signal(Path work, String name) throws IOException
    {
        Files.write(work.resolve(name), new byte[0]);
    }

    private static void await(Path work, String name) throws InterruptedException
    {
        while (!Files.exists(work.resolve(name)))
        {
            Thread.sleep(200);
        }
    }

    private static final class NullOutputStream extends OutputStream
    {
        @Override
        public void write(int b)
        {
        }

        @Override
        public void write(byte[] b, int off, int len)
        {
        }
    }
}
