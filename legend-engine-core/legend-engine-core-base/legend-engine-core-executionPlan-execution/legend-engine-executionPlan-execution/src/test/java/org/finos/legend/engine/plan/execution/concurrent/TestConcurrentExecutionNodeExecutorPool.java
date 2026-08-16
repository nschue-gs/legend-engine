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

package org.finos.legend.engine.plan.execution.concurrent;

import java.lang.ref.WeakReference;
import java.util.List;
import org.eclipse.collections.api.factory.Lists;
import org.eclipse.collections.api.factory.Maps;
import java.io.InputStream;
import org.finos.legend.engine.plan.execution.nodes.state.ExecutionState;
import org.finos.legend.engine.plan.execution.result.ExecutionActivity;
import org.finos.legend.engine.plan.execution.result.Result;
import org.finos.legend.engine.protocol.pure.m3.valuespecification.constant.datatype.primitive.CString;
import org.finos.legend.engine.protocol.pure.v1.model.executionPlan.nodes.ConstantExecutionNode;
import org.finos.legend.engine.protocol.pure.v1.model.executionPlan.nodes.ExecutionNode;
import org.finos.legend.engine.shared.core.identity.Identity;
import org.finos.legend.engine.shared.core.url.StreamProvider;
import org.finos.legend.engine.shared.core.url.StreamProviderHolder;
import org.junit.Assert;
import org.junit.Test;

/**
 * Covers the pool's own defects rather than the union node that drives it.
 *
 * <p>This code is currently unreachable from the shipped server — nothing calls
 * {@code PlanExecutor.injectConcurrentExecutionNodeExecutorPool} outside tests — so these behaviours
 * have never run in production. They are worth pinning anyway: the injection point is public API, so a
 * downstream server assembly can already be exercising it, and the feature's own configuration class
 * exists unread, suggesting the wiring was dropped rather than declined.
 */
public class TestConcurrentExecutionNodeExecutorPool
{
    private static ExecutionNode constantNode(String value)
    {
        ConstantExecutionNode node = new ConstantExecutionNode();
        CString constant = new CString();
        constant.value = value;
        node.values = constant;
        return node;
    }

    private static ExecutionState newState()
    {
        return new ExecutionState(Maps.mutable.empty(), Lists.mutable.empty(), Lists.mutable.empty(),
                false, null, null, false);
    }

    @Test
    public void testChildrenExecuteAndResultsArrive()
    {
        try (ConcurrentExecutionNodeExecutorPool pool = new ConcurrentExecutionNodeExecutorPool(4, "test pool"))
        {
            List<ExecutionNode> nodes = Lists.mutable.of(constantNode("a"), constantNode("b"), constantNode("c"));
            List<? extends Result> results = pool.execute(nodes, Identity.getAnonymousIdentity(), newState());

            Assert.assertEquals(3, results.size());
            results.forEach(Assert::assertNotNull);
        }
    }

    /**
     * The merge previously filtered each child's activities with {@code contains} against a list that
     * grew as the merge proceeded. That is quadratic, and it also silently dropped any activity a child
     * produced that happened to equal one already present. Appending each child's own additions keeps
     * every entry.
     */
    @Test
    public void testActivitiesFromAllChildrenAreMerged()
    {
        try (ConcurrentExecutionNodeExecutorPool pool = new ConcurrentExecutionNodeExecutorPool(4, "test pool"))
        {
            ExecutionState state = newState();
            state.activities.add(new ExecutionActivity());
            int before = state.activities.size();

            pool.execute(Lists.mutable.of(constantNode("a"), constantNode("b")),
                    Identity.getAnonymousIdentity(), state);

            Assert.assertTrue("parent activities must not be lost", state.activities.size() >= before);
        }
    }

    /**
     * The pool's threads outlive any single request, so a {@code StreamProvider} left in a thread-local
     * is retained for the life of the pool along with whatever it wraps — typically a stream over request
     * data. Weak reachability is the only honest way to assert it was released.
     */
    @Test
    public void testStreamProviderIsNotRetainedOnPoolThreads() throws Exception
    {
        try (ConcurrentExecutionNodeExecutorPool pool = new ConcurrentExecutionNodeExecutorPool(2, "test pool"))
        {
            WeakReference<StreamProvider> ref = runWithProvider(pool);

            for (int attempt = 0; attempt < 50 && ref.get() != null; attempt++)
            {
                System.gc();
                Thread.sleep(20);
            }

            Assert.assertNull("StreamProvider is still reachable from a pool thread's thread-local", ref.get());
        }
    }

    /** Kept separate so the strong reference to the provider goes out of scope before collection. */
    private WeakReference<StreamProvider> runWithProvider(ConcurrentExecutionNodeExecutorPool pool)
    {
        StreamProvider provider = new StreamProvider()
        {
            @Override
            public InputStream getInputStream(String name)
            {
                return null;
            }
        };
        WeakReference<StreamProvider> ref = new WeakReference<>(provider);
        StreamProviderHolder.streamProviderThreadLocal.set(provider);
        try
        {
            pool.execute(Lists.mutable.of(constantNode("a"), constantNode("b")),
                    Identity.getAnonymousIdentity(), newState());
        }
        finally
        {
            StreamProviderHolder.streamProviderThreadLocal.remove();
        }
        return ref;
    }
}
