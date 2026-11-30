import * as SQLite from 'expo-sqlite';

export async function checkLocalDatabase() {
  const db = await SQLite.openDatabaseAsync('laoban-foundation.db');
  try {
    await db.execAsync('PRAGMA foreign_keys = ON; CREATE TABLE IF NOT EXISTS foundation_metadata (id INTEGER PRIMARY KEY CHECK(id=1), label TEXT NOT NULL); INSERT OR IGNORE INTO foundation_metadata VALUES (1, \'sprint-0\');');
    const result = await db.getFirstAsync<{ label: string }>('SELECT label FROM foundation_metadata WHERE id = 1');
    if (result?.label !== 'sprint-0') throw new Error('SQLite smoke test failed');
    return result.label;
  } finally {
    await db.closeAsync();
  }
}
