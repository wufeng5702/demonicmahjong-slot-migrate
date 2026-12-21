package site.wufeng.demonicmahjong.slotmigrate

import android.database.sqlite.SQLiteDatabase
import java.io.File

data class SlotRow(
    val id: Long,
    val slotIndex: Int,
    val userAccount: String,
    val json: String,
) {
    val sizeBytes: Int get() = json.toByteArray(Charsets.UTF_8).size

    val preview: String get() = json.replace('\n', ' ').take(120)
}

object SlotDb {
    fun read(dbFile: File): List<SlotRow> {
        // The database is an app-owned copy in the inbox; read-write lets
        // SQLite recover a copied WAL instead of failing on a missing -shm.
        val db = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            db.rawQuery(
                "SELECT id, slotIndex, userAccount, jsonString FROM slot ORDER BY slotIndex, userAccount",
                null,
            ).use { cursor ->
                val rows = ArrayList<SlotRow>(cursor.count)
                while (cursor.moveToNext()) {
                    rows += SlotRow(
                        id = cursor.getLong(0),
                        slotIndex = cursor.getInt(1),
                        userAccount = cursor.getString(2).orEmpty(),
                        json = cursor.getString(3).orEmpty(),
                    )
                }
                return rows
            }
        } finally {
            db.close()
        }
    }
}
