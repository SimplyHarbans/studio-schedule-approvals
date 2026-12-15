package studio.timbre;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Standalone JDBC exercise. The studio moves a rehearsal from 10:00 to 13:00.
 * A second query snapshots the time for the front desk. The schedule and the
 * snapshot must commit together. There is no external delivery in this test.
 */
class ScheduleExportTest {
    private static final LocalTime ORIGINAL = LocalTime.of(10, 0);
    private static final LocalTime AGREED = LocalTime.of(13, 0);

    @Test
    void readingBeforeTheBatchRunsCommitsTwoDifferentTimes() throws SQLException {
        assertEquals(new Times(AGREED, ORIGINAL), move(false, false));
    }

    @Test
    void runningTheBatchBeforeTheReadPublishesTheAgreedTime() throws SQLException {
        assertEquals(new Times(AGREED, AGREED), move(true, false));
    }

    @Test
    void rollingBackAfterTheSnapshotRestoresBothOriginalTimes() throws SQLException {
        assertEquals(new Times(ORIGINAL, ORIGINAL), move(true, true));
    }

    private record Times(LocalTime schedule, LocalTime desk) {}

    private Times move(boolean executeFirst, boolean cancel) throws SQLException {
        String url = "jdbc:h2:mem:" + UUID.randomUUID();
        try (var writer = DriverManager.getConnection(url);
             var reader = DriverManager.getConnection(url);
             var sql = writer.createStatement()) {
            reader.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            sql.execute("CREATE TABLE rehearsal (id INT PRIMARY KEY, starts TIME NOT NULL)");
            sql.execute("CREATE TABLE desk_copy (id INT PRIMARY KEY, starts TIME NOT NULL)");
            sql.executeUpdate("INSERT INTO rehearsal VALUES (1, TIME '10:00:00')");
            sql.executeUpdate("INSERT INTO desk_copy SELECT * FROM rehearsal");

            writer.setAutoCommit(false);
            try (var update = writer.prepareStatement("UPDATE rehearsal SET starts = ? WHERE id = 1")) {
                update.setObject(1, AGREED);
                update.addBatch();
                if (executeFirst) execute(update);
                assertEquals(1, sql.executeUpdate("""
                    UPDATE desk_copy SET starts = (SELECT starts FROM rehearsal WHERE id = 1)
                    WHERE id = 1
                    """));
                if (!executeFirst) execute(update);

                assertEquals(new Times(AGREED, executeFirst ? AGREED : ORIGINAL), read(writer));
                // Executing the batch does not commit the transaction.
                assertEquals(new Times(ORIGINAL, ORIGINAL), read(reader));
                if (cancel) writer.rollback();
                else writer.commit();
            } finally {
                writer.rollback();
            }
            return read(reader);
        }
    }

    private void execute(PreparedStatement statement) throws SQLException {
        int[] counts = statement.executeBatch();
        assertEquals(1, counts.length);
        assertEquals(1, counts[0]);
    }

    private Times read(Connection connection) throws SQLException {
        try (var sql = connection.createStatement();
             var result = sql.executeQuery("""
                 SELECT r.starts, d.starts
                 FROM rehearsal r JOIN desk_copy d ON d.id = r.id
                 WHERE r.id = 1
                 """)) {
            assertTrue(result.next());
            return new Times(result.getObject(1, LocalTime.class), result.getObject(2, LocalTime.class));
        }
    }
}
