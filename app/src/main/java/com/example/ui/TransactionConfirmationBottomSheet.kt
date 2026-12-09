package com.example.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.ComicPanelCard
import com.example.ui.components.ComicPressButton
import com.example.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionConfirmationBottomSheet(
    title: String,
    amount: String,
    asset: String,
    recipient: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .padding(24.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = title,
                fontFamily = FredokaDisplayFamily,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            Text(
                text = "Confirm the following transaction:",
                fontFamily = SpaceGroteskFamily,
                color = TextSecondary
            )

            ComicPanelCard(
                containerColor = SurfaceCard,
                borderColor = ComicInkRim,
                cornerRadius = 16.dp,
                borderWidth = 1.75.dp,
                shadowOffset = 3.dp,
                accentStripeColor = ElectricCyan,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Amount: $amount $asset",
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold,
                        color = KaspaTea
                    )
                    Text(
                        text = "To: $recipient",
                        fontFamily = JetBrainsMonoFamily,
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                ComicPressButton(
                    onClick = onDismiss,
                    containerColor = SurfaceCard,
                    contentColor = TextPrimary,
                    borderColor = ComicInkRim,
                    modifier = Modifier.weight(1f).height(50.dp)
                ) {
                    Text("Cancel", fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.Bold)
                }
                ComicPressButton(
                    onClick = {
                        onConfirm()
                        onDismiss()
                    },
                    containerColor = KaspaTea,
                    contentColor = ComicInkOutline,
                    modifier = Modifier.weight(1f).height(50.dp)
                ) {
                    Text("Confirm & Sign", fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
