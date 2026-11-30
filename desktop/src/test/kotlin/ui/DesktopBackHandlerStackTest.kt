package com.comics8.desktop.ui

import com.comics8.desktop.DesktopBackHandlerStack
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DesktopBackHandlerStackTest {
    @Test
    fun dispatchesMostRecentlyRegisteredHandlerFirstAndFallsBackWhenEmpty() {
        val stack = DesktopBackHandlerStack()
        val calls = mutableListOf<String>()
        val outer: () -> Unit = { calls += "outer" }
        val inner: () -> Unit = { calls += "inner" }

        assertThat(stack.dispatch()).isFalse()

        stack.register(outer)
        stack.register(inner)

        assertThat(stack.dispatch()).isTrue()
        assertThat(calls).containsExactly("inner")

        stack.unregister(inner)
        assertThat(stack.dispatch()).isTrue()
        assertThat(calls).containsExactly("inner", "outer").inOrder()

        stack.unregister(outer)
        assertThat(stack.dispatch()).isFalse()
    }
}
