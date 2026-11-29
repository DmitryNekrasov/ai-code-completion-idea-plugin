package com.aicc.aicodecompletionideaplugin

import com.intellij.DynamicBundle
import org.jetbrains.annotations.Nls
import org.jetbrains.annotations.PropertyKey

private const val BUNDLE = "messages.AICCBundle"

internal object AICCBundle {
    private val instance = DynamicBundle(AICCBundle::class.java, BUNDLE)

    fun message(@PropertyKey(resourceBundle = BUNDLE) key: String, vararg params: Any): @Nls String =
        instance.getMessage(key, *params)
}
