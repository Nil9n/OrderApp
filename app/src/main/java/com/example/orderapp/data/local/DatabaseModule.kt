package com.example.orderapp.data

import android.content.Context
import androidx.room.Room
import com.example.orderapp.data.local.OrderDao
import com.example.orderapp.data.local.OrderDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideOrderDatabase(
        @ApplicationContext context: Context
    ): OrderDatabase {
        return Room.databaseBuilder(
            context,
            OrderDatabase::class.java,
            "order_app.db"
        )
            .addMigrations(OrderDatabase.MIGRATION_1_2)
            .build()
    }

    @Provides
    fun provideOrderDao(db: OrderDatabase): OrderDao = db.orderDao()
}