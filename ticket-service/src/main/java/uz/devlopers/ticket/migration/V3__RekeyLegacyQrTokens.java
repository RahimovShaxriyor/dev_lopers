package uz.devlopers.ticket.migration;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.stereotype.Component;
import uz.devlopers.ticket.service.QrTokens;

/**
 * Removes the last plain QR tokens from the database. Tickets issued before V2 had a random token stored
 * as is; they get the derived token ({@link QrTokens#tokenFor}) like every new ticket, and the plain
 * column is dropped. Their old QR codes stop working; owners see the new code on the next ticket read.
 *
 * <p>A Java migration because the new hash needs {@code QR_TOKEN_SECRET}, which SQL does not have.
 * It is a Spring bean, so Spring Boot hands it to Flyway together with the SQL migrations.
 */
@Component
public class V3__RekeyLegacyQrTokens extends BaseJavaMigration {

    private static final int BATCH_SIZE = 1_000;

    private final QrTokens qrTokens;

    public V3__RekeyLegacyQrTokens(QrTokens qrTokens) {
        this.qrTokens = qrTokens;
    }

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        try (Statement select = connection.createStatement();
             ResultSet rows = select.executeQuery("SELECT id FROM tickets WHERE legacy_qr_token IS NOT NULL");
             PreparedStatement update = connection.prepareStatement(
                     "UPDATE tickets SET qr_token_hash = ?, legacy_qr_token = NULL WHERE id = ?")) {
            int pending = 0;
            while (rows.next()) {
                UUID id = rows.getObject(1, UUID.class);
                update.setString(1, QrTokens.hash(qrTokens.tokenFor(id)));
                update.setObject(2, id);
                update.addBatch();
                if (++pending == BATCH_SIZE) {
                    update.executeBatch();
                    pending = 0;
                }
            }
            if (pending > 0) {
                update.executeBatch();
            }
        }
        try (Statement ddl = connection.createStatement()) {
            ddl.execute("ALTER TABLE tickets DROP COLUMN legacy_qr_token");
        }
    }
}
