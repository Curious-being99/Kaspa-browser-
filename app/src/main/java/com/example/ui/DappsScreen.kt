package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.network.kaspa.KaspaTransactionEngine
import com.example.ui.components.ComicIconBadgeButton
import com.example.ui.components.ComicPressButton
import com.example.ui.components.comicPanelShadow
import com.example.ui.theme.ComicInkOutline
import com.example.ui.theme.ComicInkRim
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMesh
import com.example.ui.theme.FredokaDisplayFamily
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.KaspaTea
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RedTamper
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceCardBorder
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.AppTab
import com.example.viewmodel.DecentralViewModel

@Composable
fun DappsScreen(
    viewModel: DecentralViewModel,
    modifier: Modifier = Modifier
) {
    val selectedNetwork by viewModel.selectedNetwork.collectAsState()
    val walletState by viewModel.kaspaWalletState.collectAsState()
    val testnetAddress by viewModel.testnetAddress.collectAsState()

    var customDappUrl by remember { mutableStateOf("") }
    var customUrlError by remember { mutableStateOf<String?>(null) }

    val currencySymbol = remember(selectedNetwork, testnetAddress) {
        when {
            selectedNetwork.contains("Igra", ignoreCase = true) -> "iKAS"
            selectedNetwork.contains("Testnet", ignoreCase = true) &&
                !selectedNetwork.contains("Kasplex", ignoreCase = true) -> "tKAS"
            else -> "KAS"
        }
    }

    val launchCustomUrl = {
        val raw = customDappUrl.trim()
        val normalized = when {
            raw.isBlank() -> ""
            raw.startsWith("https://", ignoreCase = true) -> raw
            raw.startsWith("http://", ignoreCase = true) -> "https://" + raw.removePrefix("http://").removePrefix("HTTP://")
            else -> "https://$raw"
        }
        val uri = runCatching { android.net.Uri.parse(normalized) }.getOrNull()
        val host = uri?.host.orEmpty()
        if (normalized.isBlank() || host.isBlank() || !host.contains('.')) {
            customUrlError = "Enter a valid https:// dApp domain or URL"
        } else {
            customUrlError = null
            viewModel.openUrlInBrowser(normalized, isExternal = false)
        }
    }

    BackHandler {
        viewModel.setTab(AppTab.KASPA_WALLET)
    }

    Scaffold(
        modifier = modifier.fillMaxSize().testTag("dapps_screen"),
        containerColor = ObsidianBg,
        topBar = {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ComicIconBadgeButton(
                    onClick = { viewModel.setTab(AppTab.KASPA_WALLET) },
                    containerColor = SurfaceCard,
                    borderColor = ComicInkRim,
                    sizeDp = 38.dp,
                    modifier = Modifier.testTag("dapps_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to wallet",
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Kaspa dApps",
                        fontFamily = FredokaDisplayFamily,
                        color = TextPrimary,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = selectedNetwork,
                        fontFamily = JetBrainsMonoFamily,
                        color = ElectricCyan,
                        fontSize = 11.5.sp
                    )
                }
            }
        }
    ) { insets ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Live Active Wallet Status Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                    border = BorderStroke(1.8.dp, ComicInkRim),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 3.dp, bottom = 3.dp)
                        .comicPanelShadow(cornerRadius = 16.dp, offsetX = 3.dp, offsetY = 3.dp)
                        .testTag("dapps_wallet_status_card")
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = CircleShape,
                                color = KaspaTea.copy(alpha = 0.14f),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.AccountBalanceWallet,
                                        contentDescription = null,
                                        tint = KaspaTea,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Connected dApp Signer",
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = selectedNetwork,
                                    color = EmeraldMesh,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            if (testnetAddress.isNotBlank()) {
                                Text(
                                    text = "${KaspaTransactionEngine.formatKas(walletState.balanceKas)} $currencySymbol",
                                    color = if (walletState.balanceKas > 0.0) KaspaTea else RedTamper,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        if (testnetAddress.isNotBlank()) {
                            Surface(
                                color = SurfaceDark,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SurfaceCardBorder.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = testnetAddress,
                                    color = TextSecondary,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        } else {
                            Text(
                                text = "Create or import a wallet to connect and sign on-chain transactions.",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                            OutlinedButton(
                                onClick = { viewModel.setTab(AppTab.KASPA_WALLET) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, KaspaTea.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Text("Open Wallet", color = KaspaTea, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                // Braid Aggregator DEX (Live Mainnet dApp)
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                    border = BorderStroke(1.8.dp, ElectricCyan),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 3.dp, bottom = 3.dp)
                        .comicPanelShadow(cornerRadius = 16.dp, offsetX = 3.dp, offsetY = 3.dp)
                        .testTag("dapps_braidswap_card")
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = CircleShape,
                                color = ElectricCyan.copy(alpha = 0.14f),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.SwapHoriz,
                                        contentDescription = null,
                                        tint = ElectricCyan,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Braid Aggregator",
                                    color = TextPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "app.braidswap.com · Kaspa Mainnet",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        Text(
                            text = "Opens the live BraidSwap Mainnet aggregator in the dApp browser with Kaspa L1 and EVM wallet signing.",
                            color = TextSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 17.sp
                        )

                        ComicPressButton(
                            onClick = { viewModel.openSwapDapp() },
                            containerColor = KaspaTea,
                            contentColor = ComicInkOutline,
                            cornerRadius = 12.dp,
                            shadowOffset = 3.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("open_braidswap_dapp_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                tint = ComicInkOutline,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Open BraidSwap",
                                fontFamily = SpaceGroteskFamily,
                                color = ComicInkOutline,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp
                            )
                        }
                    }
                }

                // Launch Any HTTPS dApp URL
                Card(
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                    border = BorderStroke(1.8.dp, ComicInkRim),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 3.dp, bottom = 3.dp)
                        .comicPanelShadow(cornerRadius = 16.dp, offsetX = 3.dp, offsetY = 3.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Language,
                                contentDescription = null,
                                tint = KaspaTea,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Launch dApp URL",
                                fontFamily = SpaceGroteskFamily,
                                color = TextPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        OutlinedTextField(
                            value = customDappUrl,
                            onValueChange = {
                                customDappUrl = it
                                customUrlError = null
                            },
                            label = { Text("https:// dApp URL") },
                            placeholder = { Text("https://app.braidswap.com") },
                            singleLine = true,
                            isError = customUrlError != null,
                            supportingText = customUrlError?.let { err ->
                                { Text(err, color = RedTamper, fontSize = 11.sp) }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Go
                            ),
                            keyboardActions = KeyboardActions(onGo = { launchCustomUrl() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = KaspaTea,
                                unfocusedBorderColor = ComicInkRim,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().testTag("dapp_custom_url_input")
                        )

                        ComicPressButton(
                            onClick = launchCustomUrl,
                            containerColor = SurfaceElevated,
                            contentColor = ElectricCyan,
                            borderColor = ElectricCyan,
                            cornerRadius = 12.dp,
                            shadowOffset = 3.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("dapp_custom_url_launch_button")
                        ) {
                            Text(
                                text = "Open in dApp Browser",
                                fontFamily = SpaceGroteskFamily,
                                color = ElectricCyan,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
