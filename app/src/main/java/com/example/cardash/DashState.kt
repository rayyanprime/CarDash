package com.example.cardash

import kotlinx.coroutines.flow.MutableStateFlow

data class NowPlaying(val title: String = "Not playing", val artist: String = "", val playing: Boolean = false)
data class NotifItem(val app: String, val title: String, val text: String)

/** Shared state between services/managers and the Compose UI. */
object DashState {
    val nowPlaying = MutableStateFlow(NowPlaying())
    val notifications = MutableStateFlow<List<NotifItem>>(emptyList())
    val iphoneNotifications = MutableStateFlow<List<NotifItem>>(emptyList())
    val iphoneStatus = MutableStateFlow("iPhone link is off")
}
