package com.tamamusic.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tamamusic.R
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted

@Composable
fun CenteredMessage(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    iconRes: Int = R.drawable.ic_music_note,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.045f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = Muted,
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
            textAlign = TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(22.dp))
            action()
        }
    }
}

@Composable
fun RetryButton(
    onClick: () -> Unit,
    label: String = stringResource(R.string.retry),
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Gold,
        contentColor = Ink,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 11.dp),
        )
    }
}

@Composable
fun SkeletonBox(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeleton-alpha",
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(Color.White.copy(alpha = 0.055f * alpha + 0.02f)),
    )
}

@Composable
fun HomeSkeleton(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        SkeletonBox(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .width(150.dp)
                .height(20.dp),
            cornerRadius = 8.dp,
        )
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            repeat(2) {
                Column {
                    SkeletonBox(
                        modifier = Modifier
                            .size(158.dp),
                        cornerRadius = 18.dp,
                    )
                    Spacer(Modifier.height(12.dp))
                    SkeletonBox(
                        modifier = Modifier
                            .width(120.dp)
                            .height(13.dp),
                        cornerRadius = 6.dp,
                    )
                    Spacer(Modifier.height(7.dp))
                    SkeletonBox(
                        modifier = Modifier
                            .width(78.dp)
                            .height(11.dp),
                        cornerRadius = 6.dp,
                    )
                }
            }
        }
        Spacer(Modifier.height(34.dp))
        SkeletonBox(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .width(170.dp)
                .height(20.dp),
            cornerRadius = 8.dp,
        )
        Spacer(Modifier.height(16.dp))
        repeat(3) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonBox(modifier = Modifier.size(52.dp), cornerRadius = 13.dp)
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    SkeletonBox(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(13.dp),
                        cornerRadius = 6.dp,
                    )
                    Spacer(Modifier.height(7.dp))
                    SkeletonBox(
                        modifier = Modifier
                            .fillMaxWidth(0.35f)
                            .height(11.dp),
                        cornerRadius = 6.dp,
                    )
                }
            }
        }
    }
}

@Composable
fun SearchSkeleton(modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        repeat(7) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonBox(modifier = Modifier.size(52.dp), cornerRadius = 13.dp)
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    SkeletonBox(
                        modifier = Modifier
                            .fillMaxWidth(0.62f)
                            .height(13.dp),
                        cornerRadius = 6.dp,
                    )
                    Spacer(Modifier.height(7.dp))
                    SkeletonBox(
                        modifier = Modifier
                            .fillMaxWidth(0.4f)
                            .height(11.dp),
                        cornerRadius = 6.dp,
                    )
                }
                Spacer(Modifier.width(16.dp))
                SkeletonBox(
                    modifier = Modifier
                        .width(28.dp)
                        .height(11.dp),
                    cornerRadius = 6.dp,
                )
            }
        }
    }
}

@Composable
fun InlineError(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = InkElevated,
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = Color.White.copy(alpha = 0.08f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            RetryButton(onClick = onRetry, label = stringResource(R.string.retry_short))
        }
    }
}
