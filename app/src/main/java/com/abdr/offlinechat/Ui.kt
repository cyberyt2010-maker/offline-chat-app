package com.abdr.offlinechat

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.io.File

// صورة المساعد: من المعرض إذا اختارها المستخدم، وإلا أيقونة افتراضية
@Composable
fun AssistantAvatar(size: Dp = 50.dp, dark: Boolean = true, refreshKey: Int = 0) {
    val context = LocalContext.current
    val path = Prefs.avatarPath(context)
    val bitmap = remember(path, refreshKey) {
        try {
            if (path.isNotBlank() && File(path).exists())
                BitmapFactory.decodeFile(path)?.asImageBitmap() else null
        } catch (_: Throwable) { null }
    }
    if (bitmap != null) {
        Image(
            bitmap, contentDescription = "صورة المساعد",
            modifier = Modifier.size(size).clip(CircleShape),
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            Modifier.size(size).clip(CircleShape)
                .background(if (dark) Color(0xFF0A0A0A) else Color.White),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.SmartToy, null,
                tint = if (dark) Color.White else Color(0xFF0A0A0A)
            )
        }
    }
}
