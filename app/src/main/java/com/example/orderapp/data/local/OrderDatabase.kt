package com.example.orderapp.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        OrderEntity::class,
        OrderItemEntity::class,
        CatalogCacheEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class OrderDatabase : RoomDatabase() {
    abstract fun orderDao(): OrderDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE orders ADD COLUMN createdAtMillis INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS order_items (
                        itemId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        orderId TEXT NOT NULL,
                        productTitle TEXT NOT NULL,
                        quantity INTEGER NOT NULL,
                        priceRub INTEGER NOT NULL,
                        FOREIGN KEY(orderId) REFERENCES orders(id) ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_order_items_orderId ON order_items(orderId)"
                )
                // Позиции для заказов, созданных в версии 1
                db.execSQL(
                    """
                    INSERT INTO order_items (orderId, productTitle, quantity, priceRub)
                    SELECT id, COALESCE(catalogProductTitle, title), items, unitPrice FROM orders
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS catalog_cache (
                        id INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        priceRub INTEGER NOT NULL,
                        cachedAtMillis INTEGER NOT NULL,
                        PRIMARY KEY(id)
                    )
                    """.trimIndent()
                )
            }
        }
    }
}