package org.osm.voicenotes.core.database

/**
 * Creates an in-memory [AppDatabase] configured with `BundledSQLiteDriver` for deterministic tests.
 */
expect fun createInMemoryTestDatabase(): AppDatabase
