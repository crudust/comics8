package com.comics8.shared.ui.components

/**
 * Stack-ordered event dispatcher that routes window-level events to the most recently
 * registered active handler.
 */
open class StackEventDispatcher<T> {
    private val handlers = LinkedHashSet<(T) -> Boolean>()

    fun register(handler: (T) -> Boolean) {
        handlers.remove(handler)
        handlers.add(handler)
    }

    fun unregister(handler: (T) -> Boolean) {
        handlers.remove(handler)
    }

    open fun dispatch(event: T): Boolean {
        val active = handlers.lastOrNull() ?: return false
        return active(event)
    }
}
