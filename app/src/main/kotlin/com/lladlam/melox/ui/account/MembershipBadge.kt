package com.lladlam.melox.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun MembershipBadge(label: String) {
    Text(label, Modifier.background(Color(0xFFFFE2A6), CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
        color = Color(0xFF663A09), fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}
