package app.sachnoi.core.database

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Database(
    entities = [
        BookEntity::class,
        ChapterEntity::class,
        TocEntryEntity::class,
        ReadingPositionEntity::class,
        BookmarkEntity::class,
        PronunciationEntity::class,
        ReadingCheckpointEntity::class,
        BookPronunciationEntity::class,
        FolderEntity::class,
        FolderBookEntity::class,
        QuoteEntity::class,
    ],
    version = 11,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        // Thư mục sách: two new tables.
        AutoMigration(from = 8, to = 9),
        // Trích dẫn: one new table.
        AutoMigration(from = 9, to = 10),
        // Thể loại của sách: one new column.
        AutoMigration(from = 10, to = 11),
    ],
    exportSchema = true,
)
abstract class SachNoiDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao

    abstract fun readingDao(): ReadingDao

    abstract fun pronunciationDao(): PronunciationDao

    abstract fun folderDao(): FolderDao

    abstract fun quoteDao(): QuoteDao
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(
        @ApplicationContext context: Context,
    ): SachNoiDatabase = Room.databaseBuilder(context, SachNoiDatabase::class.java, "sachnoi.db").build()

    @Provides
    fun bookDao(db: SachNoiDatabase): BookDao = db.bookDao()

    @Provides
    fun readingDao(db: SachNoiDatabase): ReadingDao = db.readingDao()

    @Provides
    fun pronunciationDao(db: SachNoiDatabase): PronunciationDao = db.pronunciationDao()

    @Provides
    fun folderDao(db: SachNoiDatabase): FolderDao = db.folderDao()

    @Provides
    fun quoteDao(db: SachNoiDatabase): QuoteDao = db.quoteDao()
}
