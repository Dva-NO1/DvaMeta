// Copyright 2026, AsteriskMETA contributors
// SPDX-License-Identifier: GPL-3.0

package features.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.ProjectInfo
import app.R
import engine.mihomo.BundledCore
import ui.components.AsteriskChipTone
import ui.components.AsteriskInfoChip
import ui.components.AsteriskListRow
import ui.components.AsteriskSection
import ui.icons.AsteriskIcons as Icons
import ui.theme.AsteriskShapeTokens
import ui.theme.DvaBunnyIcon
import ui.theme.DvaPalette

private const val ProjectSourceUri = "https://github.com/Asterisk4Magisk/AsteriskMETA"
private const val TelegramChannelUri = "https://t.me/Asterisk4Magisk"

@Composable
internal fun AboutIdentityHeader(
    modifier: Modifier = Modifier,
) {
    val identity = buildAboutIdentityState(
        projectName = ProjectInfo.PROJECT_NAME,
        versionName = ProjectInfo.VERSION_NAME,
        versionCode = ProjectInfo.VERSION_CODE,
        androidLibClashLiteVersion = ProjectInfo.ANDROID_LIB_CLASH_LITE_VERSION,
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 20.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AboutAppIcon(Modifier.size(96.dp))
        Spacer(Modifier.height(14.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = DvaBunnyIcon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = identity.projectName,
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        Spacer(Modifier.height(6.dp))
        AsteriskInfoChip(
            text = identity.versionLabel,
            tone = AsteriskChipTone.Secondary,
            textStyle = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun AboutAppIcon(
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(AsteriskShapeTokens.HeroContainer)
            .border(
                width = 2.5.dp,
                brush = DvaPalette.AvatarRingBrush,
                shape = AsteriskShapeTokens.HeroContainer,
            )
            .padding(3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = AsteriskShapeTokens.InnerContainer,
            color = colorResource(R.color.ic_launcher_background),
        ) {
            Image(
                painter = painterResource(R.drawable.dva_avatar),
                contentDescription = ProjectInfo.PROJECT_NAME,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
internal fun AboutRuntimeSection(
    modifier: Modifier = Modifier,
) {
    AsteriskSection(
        modifier = modifier.fillMaxWidth(),
        title = stringResource(R.string.about_runtime),
    ) {
        AboutRuntimeRow(
            "AndroidLibClashLite (${BundledCore.displayName})",
            ProjectInfo.ANDROID_LIB_CLASH_LITE_VERSION,
            Icons.Rounded.Memory,
        )
        AboutRuntimeRow("hev-socks5-tunnel", ProjectInfo.HEV_SOCKS5_TUNNEL_VERSION, Icons.Rounded.VpnLock)
    }
}

@Composable
private fun AboutRuntimeRow(name: String, version: String, icon: ImageVector) {
    AsteriskListRow(
        title = name,
        summary = version,
        leadingIcon = icon,
    )
}

@Composable
internal fun AboutLinksSection(
    title: String,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    AsteriskSection(
        modifier = modifier.fillMaxWidth(),
        title = title,
    ) {
        AboutLinkRow(
            title = stringResource(R.string.about_view_source),
            icon = Icons.Rounded.Code,
            onClick = { uriHandler.openUri(ProjectSourceUri) },
        )
        AboutLinkRow(
            title = stringResource(R.string.about_join_telegram),
            icon = Icons.AutoMirrored.Rounded.Send,
            onClick = { uriHandler.openUri(TelegramChannelUri) },
        )
    }
}

@Composable
private fun AboutLinkRow(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    AsteriskListRow(
        title = title,
        leadingIcon = icon,
        onClick = onClick,
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}
