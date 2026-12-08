package ru.clinic.repairs.repair.migrate;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

final class MigrationTargetPolicy {

    private static final Pattern SAFE_SUFFIX = Pattern.compile(".*(_migrate|_import|_test)$");

    private MigrationTargetPolicy() {
    }

    static void requireSafeTarget(String jdbcUrl, String confirmTarget) {
        URI uri = parsePostgresUri(jdbcUrl);
        String db = pathDatabase(uri.getPath());
        if (SAFE_SUFFIX.matcher(db).matches()) {
            return;
        }
        if (confirmTarget != null && confirmTarget.equals(db)) {
            return;
        }
        throw new MigrationException(
                "unsafe target database \"" + db + "\"; use *_migrate/*_import/*_test for rehearsal"
                        + " or pass --confirm-target=" + db + " after verifying the DB is empty");
    }

    static String databaseName(String jdbcUrl) {
        return pathDatabase(parsePostgresUri(jdbcUrl).getPath());
    }

    private static URI parsePostgresUri(String jdbcUrl) {
        if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:postgresql:")) {
            throw new MigrationException("jdbc-url must be jdbc:postgresql://…");
        }
        return URI.create(jdbcUrl.substring("jdbc:".length()));
    }

    private static String pathDatabase(String path) {
        if (path == null || path.isBlank() || "/".equals(path)) {
            throw new MigrationException("jdbc-url must include database name");
        }
        String db = path.startsWith("/") ? path.substring(1) : path;
        int slash = db.indexOf('/');
        if (slash >= 0) {
            db = db.substring(0, slash);
        }
        return db.toLowerCase(Locale.ROOT);
    }
}