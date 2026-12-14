package io.github.astromg01.nucleo.data.settings

import android.content.Context

/** What the app has actually observed about a route. Nothing here is estimated or invented. */
data class RouteHealth(
    val lastSuccessAt: Long,
    val lastLatencyMillis: Long,
    val lastFailureAt: Long,
    val lastFailureReason: String,
    val consecutiveFailures: Int,
)

interface RouteHealthRecorder {
    fun onSuccess(routeId: String, latencyMillis: Long)
    fun onFailure(routeId: String, reason: String)
}

/** Small SharedPreferences-backed record of recent route outcomes; reasons are sanitized policy labels. */
class RouteHealthStore(context: Context) : RouteHealthRecorder {
    private val preferences = context.applicationContext
        .getSharedPreferences("nucleo_route_health", Context.MODE_PRIVATE)

    override fun onSuccess(routeId: String, latencyMillis: Long) {
        preferences.edit()
            .putLong("$routeId.lastSuccessAt", System.currentTimeMillis())
            .putLong("$routeId.latency", latencyMillis.coerceAtLeast(0L))
            .putInt("$routeId.failures", 0)
            .apply()
    }

    override fun onFailure(routeId: String, reason: String) {
        preferences.edit()
            .putLong("$routeId.lastFailureAt", System.currentTimeMillis())
            .putString("$routeId.lastFailureReason", reason.take(160))
            .putInt("$routeId.failures", preferences.getInt("$routeId.failures", 0) + 1)
            .apply()
    }

    fun snapshot(routeId: String): RouteHealth? {
        val lastSuccess = preferences.getLong("$routeId.lastSuccessAt", 0L)
        val lastFailure = preferences.getLong("$routeId.lastFailureAt", 0L)
        if (lastSuccess == 0L && lastFailure == 0L) return null
        return RouteHealth(
            lastSuccessAt = lastSuccess,
            lastLatencyMillis = preferences.getLong("$routeId.latency", 0L),
            lastFailureAt = lastFailure,
            lastFailureReason = preferences.getString("$routeId.lastFailureReason", "").orEmpty(),
            consecutiveFailures = preferences.getInt("$routeId.failures", 0),
        )
    }

    fun forget(routeId: String) {
        preferences.edit()
            .remove("$routeId.lastSuccessAt")
            .remove("$routeId.latency")
            .remove("$routeId.failures")
            .remove("$routeId.lastFailureAt")
            .remove("$routeId.lastFailureReason")
            .apply()
    }
}
