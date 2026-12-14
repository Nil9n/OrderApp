package com.example.orderapp

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.orderapp.data.local.OrderDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

private const val TEST_DB = "migration_test.db"

@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @After
    fun tearDown() {
        context.deleteDatabase(TEST_DB)
    }

    @Test
    fun migration1To2_opensThroughRoomAndKeepsOrder(): Unit = runBlocking {
        context.deleteDatabase(TEST_DB)

        // База версии 1, как описана в schemas/1.json
        context.openOrCreateDatabase(TEST_DB, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL(
                "CREATE TABLE orders (id TEXT NOT NULL, title TEXT NOT NULL, status TEXT NOT NULL, " +
                    "items INTEGER NOT NULL, unitPrice INTEGER NOT NULL, catalogProductTitle TEXT, " +
                    "hasAddress INTEGER NOT NULL, paidAmount INTEGER NOT NULL, " +
                    "returnDaysLeft INTEGER NOT NULL, PRIMARY KEY(id))"
            )
            db.execSQL(
                "INSERT INTO orders VALUES ('1054', 'Заказ №1054', 'Created', 2, 500, NULL, 0, 0, 3)"
            )
            db.version = 1
        }

        val room = Room.databaseBuilder(context, OrderDatabase::class.java, TEST_DB)
            .addMigrations(OrderDatabase.MIGRATION_1_2)
            .build()
        try {
            // Открытие запускает миграцию и проверку схемы Room
            room.openHelper.writableDatabase
            val dao = room.orderDao()

            assertEquals(1, dao.countOrders())
            assertEquals(1054, dao.getMaxOrderNumber())
            assertEquals(0, dao.getCatalogCacheOnce().size)
            room.openHelper.writableDatabase
                .query("SELECT quantity FROM order_items WHERE orderId = '1054'")
                .use { cursor ->
                    assertEquals(true, cursor.moveToFirst())
                    assertEquals(2, cursor.getInt(0))
                }
        } finally {
            room.close()
        }
    }
}
