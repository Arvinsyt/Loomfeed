package com.arvinsyt.loomfeed.core.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arvinsyt.loomfeed.core.designsystem.LocalReduceMotion

@Composable
fun MotionAwareProgressIndicator(
    @DrawableRes staticIconRes: Int,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    strokeWidth: Dp = 2.dp,
    color: Color = LocalContentColor.current,
) {
    if (LocalReduceMotion.current) {
        Icon(
            painter = painterResource(id = staticIconRes),
            contentDescription = null,
            tint = color,
            modifier = modifier.size(size),
        )
    } else {
        CircularProgressIndicator(
            modifier = modifier.size(size),
            strokeWidth = strokeWidth,
            color = color,
        )
    }
}
