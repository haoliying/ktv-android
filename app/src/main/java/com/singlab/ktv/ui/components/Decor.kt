package com.singlab.ktv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.singlab.ktv.ui.theme.Accent
import com.singlab.ktv.ui.theme.Primary
import com.singlab.ktv.ui.theme.PrimaryLight

/** 品牌渐变（品红 → 亮粉 → 青），用于主按钮与高亮装饰。 */
val BrandGradient = Brush.linearGradient(
    listOf(Primary, PrimaryLight, Accent)
)

val PinkGradient = Brush.linearGradient(
    listOf(Primary, Color(0xFFD62278))
)

val DarkCardGradient = Brush.linearGradient(
    listOf(Color(0xFF1E1A2B), Color(0xFF151522))
)

/** 主渐变按钮：带柔和投影与渐变背景。 */
@Composable
fun GradientButton(
    text: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    gradient: Brush = BrandGradient
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .height(52.dp)
            .then(if (enabled) Modifier.shadow(12.dp, shape, ambientColor = Primary.copy(alpha = 0.5f)) else Modifier)
            .clip(shape)
            .background(if (enabled) gradient else Brush.linearGradient(listOf(Color(0xFF3A3A48), Color(0xFF2E2E3A))))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text,
                color = if (enabled) Color.White else Color(0xFF9E9EB5),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        }
    }
}

/** 次级描边按钮：暗色玻璃质感。 */
@Composable
fun GlassButton(
    text: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = Accent
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .height(52.dp)
            .clip(shape)
            .background(Color(0xFF1E1E2B))
            .border(1.dp, accent.copy(alpha = if (enabled) 0.5f else 0.15f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = if (enabled) accent else Color(0xFF6B6B7D), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text,
                color = if (enabled) accent else Color(0xFF6B6B7D),
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            )
        }
    }
}
