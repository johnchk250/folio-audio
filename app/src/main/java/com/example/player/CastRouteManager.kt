package com.example.player

import android.content.Context
import android.content.Intent
import android.media.MediaRouter
import android.os.Build
import android.provider.Settings
import com.example.data.model.CastRouteInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Discovers live audio output and wireless speaker/TV casting routes via Android's MediaRouter
 * and launches the system Media Output Switcher / Cast settings when requested.
 */
class CastRouteManager(private val context: Context) {

    private val mediaRouter = context.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter

    private val _routes = MutableStateFlow<List<CastRouteInfo>>(emptyList())
    val routes: StateFlow<List<CastRouteInfo>> = _routes.asStateFlow()

    private val _activeRouteName = MutableStateFlow("This Device")
    val activeRouteName: StateFlow<String> = _activeRouteName.asStateFlow()

    private val routerCallback = object : MediaRouter.SimpleCallback() {
        override fun onRouteSelected(router: MediaRouter?, type: Int, info: MediaRouter.RouteInfo?) {
            refreshRoutes()
        }
        override fun onRouteAdded(router: MediaRouter?, info: MediaRouter.RouteInfo?) {
            refreshRoutes()
        }
        override fun onRouteRemoved(router: MediaRouter?, info: MediaRouter.RouteInfo?) {
            refreshRoutes()
        }
        override fun onRouteChanged(router: MediaRouter?, info: MediaRouter.RouteInfo?) {
            refreshRoutes()
        }
    }

    init {
        runCatching {
            mediaRouter?.addCallback(
                MediaRouter.ROUTE_TYPE_LIVE_AUDIO or MediaRouter.ROUTE_TYPE_LIVE_VIDEO,
                routerCallback
            )
        }
        refreshRoutes()
    }

    fun refreshRoutes() {
        val router = mediaRouter ?: return
        val selected = router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
        val count = router.routeCount
        val list = mutableListOf<CastRouteInfo>()
        for (i in 0 until count) {
            val info = router.getRouteAt(i)
            val name = info.name?.toString()?.takeIf { it.isNotBlank() } ?: "Audio Device ${i + 1}"
            val desc = info.description?.toString().orEmpty()
            val isDefault = info == router.defaultRoute
            list.add(
                CastRouteInfo(
                    id = "route_$i",
                    name = if (isDefault) "This Device ($name)" else name,
                    description = desc.ifBlank { if (isDefault) "Built-in Speaker / Wired Audio" else "Wireless Audio / Cast Output" },
                    isWireless = !isDefault,
                    isSelected = info == selected
                )
            )
        }
        _routes.value = list
        _activeRouteName.value = selected?.name?.toString()?.takeIf { it.isNotBlank() } ?: "This Device"
    }

    fun selectRouteById(routeId: String) {
        val router = mediaRouter ?: return
        val idx = routeId.removePrefix("route_").toIntOrNull() ?: return
        if (idx in 0 until router.routeCount) {
            val route = router.getRouteAt(idx)
            runCatching {
                router.selectRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, route)
            }
            refreshRoutes()
        }
    }

    fun openSystemCastPicker(): Boolean {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").apply {
                    putExtra("package_name", context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
            add(Intent(Settings.ACTION_CAST_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            add(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        }
        for (intent in intents) {
            if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) {
                return true
            }
        }
        return false
    }
}
