package org.holidaylink.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.holidaylink.app.R
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.MonetiseApi
import org.holidaylink.app.net.MonetiseStatus
import org.holidaylink.app.net.MonetiseStore
import org.holidaylink.app.net.ugx
import org.holidaylink.app.net.userMessage

private val GateGold = Color(0xFFFFC83D)
private val GateInk = Color(0xFF1B1436)

/**
 * Full-screen access fee page. Shown instead of the app while the admin has the fee switched
 * on and this account has no active access; it disappears by itself as soon as the payment
 * is confirmed.
 */
@Composable
fun AccessFeeScreen(
    status: MonetiseStatus,
    initialPhone: String,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = FirebaseBackend.uid.orEmpty()
    val fee = status.accessFee
    val amountText = ugx(fee.amount)

    var phone by remember { mutableStateOf(initialPhone) }
    LaunchedEffect(initialPhone) { if (phone.isBlank() && initialPhone.isNotBlank()) phone = initialPhone }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var pendingRef by remember { mutableStateOf("") }

    fun startPay() {
        if (busy || uid.isBlank()) return
        val p = phone.trim()
        if (p.length < 7) {
            error = "Enter the mobile money number you will pay with."
            return
        }
        error = ""
        notice = ""
        busy = true
        scope.launch {
            val res = MonetiseApi.startPayment(context, uid, "access", null, p)
            busy = false
            res.onSuccess { started ->
                when {
                    started.free -> {
                        notice = "Access unlocked."
                        MonetiseStore.refresh(context, uid)
                    }
                    started.reference.isNotBlank() -> pendingRef = started.reference
                    else -> error = "Couldn't start the payment. Try again."
                }
            }.onFailure { error = it.userMessage("Couldn't start the payment. Check your internet.") }
        }
    }

    fun checkNow() {
        val ref = pendingRef
        if (ref.isBlank()) return
        scope.launch {
            val v = MonetiseApi.verifyPayment(context, ref).getOrNull() ?: return@launch
            when {
                v.paid -> {
                    pendingRef = ""
                    notice = "Payment confirmed."
                    MonetiseStore.refresh(context, uid)
                }
                v.status == "failed" || v.status == "revoked" -> {
                    pendingRef = ""
                    error = "The payment did not go through. You can try again."
                }
                else -> error = "Not confirmed yet. If you approved the prompt, give it a moment — this page keeps checking."
            }
        }
    }

    LaunchedEffect(pendingRef, uid) {
        val ref = pendingRef
        if (ref.isBlank() || uid.isBlank()) return@LaunchedEffect
        var attempts = 0
        while (isActive && attempts < 120 && pendingRef == ref) {
            delay(3000)
            attempts++
            val v = MonetiseApi.verifyPayment(context, ref).getOrNull() ?: continue
            when {
                v.paid -> {
                    pendingRef = ""
                    notice = "Payment confirmed."
                    MonetiseStore.refresh(context, uid)
                    return@LaunchedEffect
                }
                v.status == "failed" || v.status == "revoked" -> {
                    pendingRef = ""
                    error = "The payment did not go through. You can try again."
                    return@LaunchedEffect
                }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0E0B1F), Color(0xFF1B1436), Color(0xFF2B1B52))
                )
            )
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(R.drawable.holidaylink_icon),
                contentDescription = "HolidayLink",
                modifier = Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(24.dp))
            )
            Spacer(Modifier.height(18.dp))
            Text(
                "HolidayLink access",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (fee.isSubscription) {
                    "Activate HolidayLink for ${fee.periodDays} days. When it ends you'll be asked to pay again to keep using the app."
                } else {
                    "One payment unlocks HolidayLink for good. No renewals and nothing else to pay later."
                },
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                lineHeight = 21.sp
            )
            Spacer(Modifier.height(22.dp))

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, GateGold.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    if (fee.isSubscription) "Every ${fee.periodDays} days" else "One-time payment",
                    color = GateGold,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    amountText,
                    color = Color.White,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    if (fee.isSubscription) "Access lasts ${fee.periodDays} days, then renew to continue." else "Pay once, keep access forever.",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(20.dp))

            if (pendingRef.isBlank()) {
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Mobile money number") },
                    placeholder = { Text("07XX XXX XXX") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = GateGold,
                        focusedBorderColor = GateGold,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.35f),
                        focusedLabelColor = GateGold,
                        unfocusedLabelColor = Color.White.copy(alpha = 0.7f),
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { startPay() },
                    enabled = !busy,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = GateGold, contentColor = GateInk),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    Text(if (busy) "Starting…" else "Pay $amountText", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(18.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = GateGold, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Waiting for payment", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Check your phone and approve the payment prompt. Stay in the app — this page unlocks itself once the payment goes through.",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { checkNow() }) { Text("Check now", color = GateGold) }
                        TextButton(onClick = { pendingRef = ""; error = "" }) { Text("Cancel", color = Color.White.copy(alpha = 0.7f)) }
                    }
                }
            }

            if (error.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(error, color = Color(0xFFFF8A80), fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            if (notice.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(notice, color = Color(0xFF7BE0A3), fontSize = 13.sp, textAlign = TextAlign.Center)
            }

            Spacer(Modifier.height(18.dp))
            Text(
                "Prices are in Ugandan Shillings (UGX). You approve the payment on your phone.",
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onSignOut) {
                Text("Sign out", color = Color.White.copy(alpha = 0.75f))
            }
        }
    }
}
