# Keep rules for R8 (used by the local "releaseTest" variant).

# Room creates the generated *_Impl database through its no-arg constructor via reflection.
# The library rule keeps only the class, so R8 removes the constructor and
# WorkManager (androidx.startup) crashes the app at launch.
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# WorkManager creates InputMerger implementations (OverwritingInputMerger, ...) by reflection
# via the no-arg constructor, which R8 removes.
-keep class * extends androidx.work.InputMerger { <init>(); }

# Retrofit/kotlinx-serialization response models. Some are never read in code (e.g.
# MessageResponse is only checked via isSuccessful), so R8 would drop them and replace
# the generic type with Object: "Unable to create converter for class java.lang.Object".
-keep class com.bond.loveletter.data.model.** { *; }
