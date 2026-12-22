package com.wusui.androidautoclick.data

import com.wusui.androidautoclick.engine.SessionType

/**
 * What a start of [com.wusui.androidautoclick.service.OverlayService] should
 * do with the in-memory (or restored) session.
 *
 * A sticky restart delivers a null intent. That must keep a saved session,
 * not replace it with a fresh single point. An explicit type from the
 * activity always starts that type, including when a session is already open.
 */
object SessionStartPolicy {
    sealed class Action {
        data class Begin(val type: SessionType) : Action()
        data object Keep : Action()
        data object Stop : Action()
    }

    fun resolve(
        requestedTypeName: String?,
        sessionAlreadyOpen: Boolean,
        restartedWithoutUserRequest: Boolean
    ): Action {
        if (restartedWithoutUserRequest) {
            return if (sessionAlreadyOpen) Action.Keep else Action.Stop
        }
        if (!requestedTypeName.isNullOrBlank()) {
            return Action.Begin(parseType(requestedTypeName))
        }
        return if (sessionAlreadyOpen) Action.Keep else Action.Begin(SessionType.SINGLE)
    }

    fun parseType(name: String): SessionType = try {
        SessionType.valueOf(name.trim())
    } catch (_: Exception) {
        SessionType.SINGLE
    }
}
