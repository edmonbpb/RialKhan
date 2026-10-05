package com.rialkhan.app

import android.app.Application

/**
 * The application class named in AndroidManifest.
 *
 * It holds nothing. Room's singleton is reached where it is used — `AppDatabase.getDatabase` in
 * [com.rialkhan.app.ui.viewmodel.MainViewModel] — and the `database` / `historyRepository` /
 * `chatRepository` properties that used to sit here were a second copy of the same seam with zero
 * readers (B-6), which is how a dead path survives a rewrite and then gets documented as the
 * architecture.
 */
class RialKhanApp : Application()
