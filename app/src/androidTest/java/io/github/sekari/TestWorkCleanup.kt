package io.github.sekari

import android.database.sqlite.SQLiteDatabase

/** Removes only the works created by an app test, within the caller's transaction. */
internal fun SQLiteDatabase.deleteTestWorks(vararg titles: String) {
    val work = "SELECT id FROM works WHERE title IN (${titles.joinToString { "?" }})"
    val edition = "SELECT id FROM editions WHERE workId IN ($work)"
    val link = "SELECT id FROM platform_links WHERE editionId IN ($edition)"
    delete("reading_history", "workId IN ($work)", titles)
    delete("holding_ranges", "platformLinkId IN ($link)", titles)
    delete("platform_links", "editionId IN ($edition)", titles)
    delete("editions", "workId IN ($work)", titles)
    delete("work_merge_commits", "keptWorkId IN ($work)", titles)
    delete("works", "id IN ($work)", titles)
}
