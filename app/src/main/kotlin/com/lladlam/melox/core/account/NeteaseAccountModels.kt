package com.lladlam.melox.core.account

data class NeteaseAccountProfile(
    val userId: Long,
    val nickname: String,
    val avatarUrl: String?,
    val backgroundUrl: String?,
    val signature: String?,
    val vipType: Int = 0,
    internal val membershipLabel: String? = if (vipType > 0) "网易云 VIP" else null,
)
