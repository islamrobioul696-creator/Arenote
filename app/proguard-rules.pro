# Keep custom span classes used in RichText serialization
-keep class com.arenote.app.Bold { *; }
-keep class com.arenote.app.Italic { *; }
-keep class com.arenote.app.Under { *; }

# Keep Room database, entities, and DAOs
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }

# Keep local reminder receivers
-keep class com.arenote.app.ReminderReceiver { *; }
-keep class com.arenote.app.BootReceiver { *; }

# Keep line numbers for stack traces in mapping.txt
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
