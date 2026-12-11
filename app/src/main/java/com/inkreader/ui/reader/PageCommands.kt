package com.inkreader.ui.reader

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

enum class PageCommand { NEXT, PREV }

/** Hardware keys (volume, page buttons, BT remotes) routed from the Activity to the reader. */
object PageKeys {
    @Volatile var readerActive = false
    @Volatile var invertVolume = false
    private val _commands = MutableSharedFlow<PageCommand>(extraBufferCapacity = 8)
    val commands: SharedFlow<PageCommand> = _commands
    fun emit(cmd: PageCommand) = _commands.tryEmit(cmd)
}
