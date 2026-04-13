package com.jarmcp;

import com.jarmcp.db.CodeDatabase;
import com.jarmcp.mcp.McpServerApp;

import java.nio.file.Path;
import java.nio.file.Paths;

public class Main {

    public static void main(String[] args) throws Exception {
        String dbPath = System.getenv("JARMCP_DB");
        if (dbPath == null || dbPath.isEmpty()) {
            // Default: .jarmcp/index.db in the current working directory (project-local)
            dbPath = Paths.get(System.getProperty("user.dir"), ".jarmcp", "index.db").toString();
        }

        // Ensure parent directory exists
        Path dbDir = Paths.get(dbPath).getParent();
        if (dbDir != null) {
            dbDir.toFile().mkdirs();
        }

        System.err.println("jarmcp: using database at " + dbPath);

        CodeDatabase db = new CodeDatabase(dbPath);
        McpServerApp server = new McpServerApp(db);
        server.start();
    }
}
