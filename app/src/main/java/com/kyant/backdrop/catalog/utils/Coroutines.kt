package com.kyant.backdrop.catalog.utils

import kotlinx.coroutines.android.awaitFrame as coroutineAwaitFrame

suspend fun awaitFrame() {
    coroutineAwaitFrame()
}
