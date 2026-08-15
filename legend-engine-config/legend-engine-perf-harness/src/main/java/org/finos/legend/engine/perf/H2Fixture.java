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

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.h2.tools.Server;

/**
 * An H2 TCP server seeded exactly once, for plans that use a {@code static} datasource specification.
 *
 * <p>This exists because {@code h2Local} cannot be used for benchmarking. Its
 * {@code LocalH2DataSourceSpecification.getConnection} re-executes every entry of
 * {@code testDataSetupSqls} on <em>every connection acquisition</em>
 * ({@code LocalH2DataSourceSpecification.java:80-87}), so a plan whose setup drops the schema,
 * recreates the table and inserts N rows pays all of that on each execution. A benchmark built on it
 * measures H2 DDL and DML, not Legend.
 *
 * <p>Legend reaches H2 over TCP even for in-memory databases — {@code H2Manager.buildURL} returns
 * {@code jdbc:h2:tcp://host:port/mem:name} — so serving the fixture from a real TCP server keeps the
 * transport identical to what {@code h2Local} would have used. Store time is small but not zero, and
 * that is a property of the engine's own connection path rather than an artifact of the harness.
 *
 * <p>The database is held open by a parked connection: an in-memory H2 database is discarded when its
 * last connection closes, which would silently empty the table between benchmark invocations.
 */
public final class H2Fixture
{
    private static final Object LOCK = new Object();

    private static Server server;
    private static Connection keepAlive;
    private static int port;
    private static int seededRowCount = -1;

    private H2Fixture()
    {
    }

    public static int start(int rowCount)
    {
        synchronized (LOCK)
        {
            try
            {
                if (server == null)
                {
                    // H2 2.x refuses to create a database over TCP unless -ifNotExists is set.
                    server = Server.createTcpServer("-tcpPort", "0", "-tcpDaemon", "-ifNotExists").start();
                    port = server.getPort();
                    keepAlive = DriverManager.getConnection(url(), "sa", "");
                }
                if (seededRowCount != rowCount)
                {
                    seed(rowCount);
                    seededRowCount = rowCount;
                }
                return port;
            }
            catch (SQLException e)
            {
                throw new RuntimeException("could not start H2 fixture", e);
            }
        }
    }

    public static String databaseName()
    {
        return "perfdb";
    }

    private static String url()
    {
        return "jdbc:h2:tcp://localhost:" + port + "/mem:" + databaseName()
                + ";DB_CLOSE_DELAY=-1;NON_KEYWORDS=ANY,ASYMMETRIC,AUTHORIZATION,CAST,CURRENT_PATH,"
                + "CURRENT_ROLE,DAY,DEFAULT,ELSE,END,HOUR,KEY,MINUTE,MONTH,SECOND,SESSION_USER,SET,"
                + "SOME,SYMMETRIC,SYSTEM_USER,TO,UESCAPE,USER,VALUE,WHEN,YEAR,OVER;MODE=LEGACY";
    }

    private static void seed(int rowCount) throws SQLException
    {
        try (Statement statement = keepAlive.createStatement())
        {
            statement.execute("drop schema if exists MAIN_SCHEMA cascade");
            statement.execute("create schema MAIN_SCHEMA");
            statement.execute("create table MAIN_SCHEMA.PERSON_TABLE("
                    + "AGE INT, FIRST_NAME VARCHAR(100), LAST_NAME VARCHAR(100))");
            statement.executeUpdate("insert into MAIN_SCHEMA.PERSON_TABLE(AGE, FIRST_NAME, LAST_NAME) "
                    + "select X, concat('first_', X), concat('last_', X) from system_range(1, " + rowCount + ")");
        }
    }
}
