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

import java.io.ByteArrayOutputStream;
import org.eclipse.collections.api.factory.Maps;
import org.finos.legend.engine.plan.execution.PlanExecutor;
import org.finos.legend.engine.plan.execution.result.Result;
import org.finos.legend.engine.plan.execution.result.StreamingResult;
import org.finos.legend.engine.plan.execution.result.serialization.SerializationFormat;
import org.finos.legend.engine.protocol.pure.v1.model.executionPlan.SingleExecutionPlan;
import org.finos.legend.engine.shared.core.identity.Identity;

/**
 * Validates that the fixture plan actually executes end to end before any JMH wrapping is layered
 * on top. Run with {@code java -cp benchmarks.jar org.finos.legend.engine.perf.Smoke}.
 */
public class Smoke
{
    public static void main(String[] args) throws Exception
    {
        int rowCount = args.length > 0 ? Integer.parseInt(args[0]) : 1000;

        PlanExecutor executor = PlanExecutor.newPlanExecutorWithAvailableStoreExecutors(false);
        SingleExecutionPlan plan = PlanFixtures.relationalTdsPlan(rowCount);

        for (SerializationFormat format : new SerializationFormat[]{SerializationFormat.DEFAULT, SerializationFormat.PURE, SerializationFormat.CSV})
        {
            long start = System.nanoTime();
            Result result = executor.execute(plan, Maps.mutable.empty(), null, Identity.getAnonymousIdentity());
            ByteArrayOutputStream sink = new ByteArrayOutputStream();
            ((StreamingResult) result).stream(sink, format);
            long elapsedMillis = (System.nanoTime() - start) / 1_000_000L;

            System.out.println(format + ": " + sink.size() + " bytes in " + elapsedMillis + " ms");
        }

        System.out.println("OK rows=" + rowCount);

        // Hikari housekeeping and ConnectionStateManager's scheduler are non-daemon, so the JVM does
        // not exit on its own once a pool has been created.
        System.exit(0);
    }
}
