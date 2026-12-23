package org.osm.voicenotes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Type-safe navigation destinations across the vertical feature modules in `:composeApp`.
 */
sealed interface AppDestination {
    /** Tab: the home screen with the record button. */
    data object Record : AppDestination

    /** Tab: the Notes list. */
    data object StagedNotesList : AppDestination

    /** Tab: settings. */
    data object Settings : AppDestination
    data class NoteReviewDetail(val noteId: String) : AppDestination
    data object OsmAccount : AppDestination
    data object Diagnostics : AppDestination
    data object DrivingMode : AppDestination

    /** Tabs show the bottom navigation bar. */
    val isTab: Boolean
        get() = this == Record || this == StagedNotesList || this == Settings
}

/**
 * The app's back stack. The Record tab is always at the bottom, so that back from another tab
 * returns there and back from Record leaves the app.
 *
 * The platform keeps an instance for as long as the screen exists and saves it with [save], so
 * that rotating the phone, or Android ending the process, does not lose the current screen.
 */
class AppNavigator(initialStack: List<AppDestination> = listOf(AppDestination.Record)) {

    var backStack: List<AppDestination> by mutableStateOf(initialStack.ifEmpty { listOf(AppDestination.Record) })
        private set

    val current: AppDestination
        get() = backStack.last()

    val canGoBack: Boolean
        get() = backStack.size > 1

    fun selectTab(tab: AppDestination) {
        require(tab.isTab) { "$tab is not a tab" }
        backStack = if (tab == AppDestination.Record) {
            listOf(AppDestination.Record)
        } else {
            listOf(AppDestination.Record, tab)
        }
    }

    fun open(destination: AppDestination) {
        if (current != destination) backStack = backStack + destination
    }

    /** Returns false when there is nothing to go back to. */
    fun back(): Boolean {
        if (!canGoBack) return false
        backStack = backStack.dropLast(1)
        return true
    }

    /** Shows one note with the Notes list behind it, e.g. after a tap on its notification. */
    fun openNote(noteId: String) {
        backStack = listOf(
            AppDestination.Record,
            AppDestination.StagedNotesList,
            AppDestination.NoteReviewDetail(noteId)
        )
    }

    fun openDrivingMode() {
        backStack = listOf(AppDestination.Record, AppDestination.DrivingMode)
    }

    /** The back stack as strings, for the platform's saved instance state. */
    fun save(): List<String> = backStack.map { destination ->
        when (destination) {
            AppDestination.Record -> RECORD
            AppDestination.StagedNotesList -> NOTES
            AppDestination.Settings -> SETTINGS
            AppDestination.OsmAccount -> ACCOUNT
            AppDestination.Diagnostics -> DIAGNOSTICS
            AppDestination.DrivingMode -> DRIVING
            is AppDestination.NoteReviewDetail -> REVIEW_PREFIX + destination.noteId
        }
    }

    companion object {
        private const val RECORD = "record"
        private const val NOTES = "notes"
        private const val SETTINGS = "settings"
        private const val ACCOUNT = "account"
        private const val DIAGNOSTICS = "diagnostics"
        private const val DRIVING = "driving"
        private const val REVIEW_PREFIX = "review:"

        /** Recreates a navigator from [save], or null when there is nothing to restore. */
        fun restore(saved: List<String>?): AppNavigator? {
            val stack = saved.orEmpty().mapNotNull { entry ->
                when {
                    entry == RECORD -> AppDestination.Record
                    entry == NOTES -> AppDestination.StagedNotesList
                    entry == SETTINGS -> AppDestination.Settings
                    entry == ACCOUNT -> AppDestination.OsmAccount
                    entry == DIAGNOSTICS -> AppDestination.Diagnostics
                    entry == DRIVING -> AppDestination.DrivingMode
                    entry.startsWith(REVIEW_PREFIX) ->
                        AppDestination.NoteReviewDetail(entry.removePrefix(REVIEW_PREFIX))
                    else -> null
                }
            }
            return if (stack.isEmpty()) null else AppNavigator(stack)
        }
    }
}
