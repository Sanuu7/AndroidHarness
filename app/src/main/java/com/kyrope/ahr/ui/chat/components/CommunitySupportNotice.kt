package com.kyrope.ahr.ui.chat.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kyrope.ahr.R
import com.kyrope.ahr.ui.theme.HarnessControlShape

/** Community support in the drawer footer; no funding notice or donation action. */
@Composable
internal fun CommunitySupportNotice() {
    val context = LocalContext.current
    val noBrowserDiscord = stringResource(R.string.discord_no_browser)
    fun open(url: String, fallback: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, fallback, Toast.LENGTH_LONG).show()
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        SupportChip(
            painterResource(R.drawable.ic_discord), DiscordBlurple, Color.White,
            stringResource(R.string.chat_support_discord), stringResource(R.string.discord_open_invite),
        ) { open(DISCORD_INVITE_URL, noBrowserDiscord) }
    }
}

@Composable
private fun SupportChip(icon: Painter, badge: Color, tint: Color?, label: String, clickLabel: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = HarnessControlShape
    Row(
        Modifier
            .clip(shape)
            .clickable(role = Role.Button, onClickLabel = clickLabel, onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(start = 8.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp).background(badge, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            if (tint != null) Icon(icon, null, Modifier.size(14.dp), tint = tint)
            else Image(icon, null, Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
    }
}
