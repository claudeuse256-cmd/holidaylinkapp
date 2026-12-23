package org.holidaylink.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.MonetiseApi
import org.holidaylink.app.net.MonetiseStore
import org.holidaylink.app.net.PremiumPlan
import org.holidaylink.app.net.ugx
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin

private val PremGold = Color(0xFFF5C443)
private val PremGoldLight = Color(0xFFFFE9A8)
private val PremGoldDeep = Color(0xFFD99A00)
private val PremInk = Color(0xFF15102B)
private val PremSub = Color.White.copy(alpha = 0.66f)

/**
 * HolidayLink Premium, styled after Telegram's premium preview: dark starry gradient, a slowly
 * turning gold crown, feature rows, tier cards with automatic discounts and a gold continue bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionScreen(onBack: () -> Unit, initialPhone: String = "") {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = FirebaseBackend.uid.orEmpty()
    val status by MonetiseStore.status.collectAsState()
    val premium = status?.premiumActive() == true
    val premiumState = status?.premium
    val plans = status?.plans.orEmpty()

    var selectedId by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf(initialPhone) }
    LaunchedEffect(initialPhone) { if (phone.isBlank() && initialPhone.isNotBlank()) phone = initialPhone }
    var busy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var pendingRef by remember { mutableStateOf("") }
    var supportOpen by remember { mutableStateOf(false) }

    LaunchedEffect(plans) {
        if (plans.isNotEmpty() && plans.none { it.id == selectedId }) {
            selectedId = (plans.filter { !it.lifetime }.maxByOrNull { it.discount } ?: plans.first()).id
        }
    }

    LaunchedEffect(uid) {
        if (uid.isNotBlank()) {
            MonetiseStore.start(context, uid)
            MonetiseStore.refresh(context, uid)
            MonetiseStore.refreshStickers(context)
            MonetiseStore.refreshEffects(context, uid)
        }
    }

    fun refreshAll() {
        if (uid.isBlank() || refreshing) return
        refreshing = true
        scope.launch {
            MonetiseStore.refresh(context, uid)
            MonetiseStore.refreshStickers(context)
            MonetiseStore.refreshEffects(context, uid)
            refreshing = false
        }
    }

    fun buy() {
        val plan = plans.firstOrNull { it.id == selectedId } ?: return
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
            val res = MonetiseApi.startPayment(context, uid, "premium", plan.id, p)
            busy = false
            res.onSuccess { started ->
                when {
                    started.free -> {
                        notice = "Premium activated."
                        MonetiseStore.refresh(context, uid)
                    }
                    started.reference.isNotBlank() -> pendingRef = started.reference
                    else -> error = "Couldn't start the payment. Try again."
                }
            }.onFailure { error = it.message ?: "Couldn't start the payment. Check your internet." }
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
                    notice = "Welcome to HolidayLink Premium."
                    MonetiseStore.refresh(context, uid)
                    MonetiseStore.refreshStickers(context)
                    MonetiseStore.refreshEffects(context, uid)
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
                    notice = "Welcome to HolidayLink Premium."
                    MonetiseStore.refresh(context, uid)
                    MonetiseStore.refreshStickers(context)
                    MonetiseStore.refreshEffects(context, uid)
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

    val selectedPlan = plans.firstOrNull { it.id == selectedId }
    val canBuy = !busy && pendingRef.isBlank() && selectedPlan != null && !premiumState?.lifetime.orFalse() && !premiumState?.developer.orFalse()

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF07060F), Color(0xFF120F26), Color(0xFF1E163E), Color(0xFF0B0A12))
                )
            )
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        Text("HolidayLink Premium", fontWeight = FontWeight.Bold, color = Color.White)
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                        }
                    },
                    actions = {
                        IconButton(onClick = { refreshAll() }) {
                            if (refreshing) {
                                CircularProgressIndicator(Modifier.size(18.dp), color = PremGold, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, "Refresh", tint = Color.White)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                )
            },
            bottomBar = {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xD90B0A12))
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    when {
                        pendingRef.isNotBlank() -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), color = PremGold, strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text("Waiting for payment", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Check your phone and approve the payment prompt. Stay in the app — Premium turns on by itself once the payment goes through.",
                                color = PremSub,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { checkNow() }) { Text("Check now", color = PremGold) }
                                TextButton(onClick = { pendingRef = ""; error = "" }) { Text("Cancel", color = PremSub) }
                            }
                        }
                        premiumState?.lifetime.orFalse() || premiumState?.developer.orFalse() -> {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White.copy(alpha = 0.08f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (premiumState?.developer.orFalse()) "Developer Premium is active on this account"
                                    else "Lifetime Premium — nothing more to pay",
                                    color = PremGoldLight,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        selectedPlan != null -> {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .alpha(if (canBuy) 1f else 0.5f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Brush.horizontalGradient(listOf(Color(0xFFFFE082), PremGold, PremGoldDeep)))
                                    .clickable(enabled = canBuy) { buy() },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (busy) "Starting…"
                                    else (if (premium) "Extend — " else "Continue — ") + ugx(selectedPlan.price),
                                    color = PremInk,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            }
                        }
                    }
                }
            }
        ) { inner ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(inner)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
            ) {
                // ---- hero: glowing, rotating 3D crown
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(228.dp),
                    contentAlignment = Alignment.Center
                ) {
                    HeroGlowAndCrown()
                }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (premium) "You're a Premium member" else "HolidayLink Premium",
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Exclusive icons, stickers, themes and more — made possible by members like you.",
                        color = PremSub,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 20.sp
                    )
                }
                Spacer(Modifier.height(16.dp))

                // ---- current status card
                val ps = premiumState
                if (premium && ps != null) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(PremGold.copy(alpha = 0.22f), PremGold.copy(alpha = 0.06f))
                                )
                            )
                            .border(1.dp, PremGold.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text(
                            when {
                                ps.lifetime -> "Lifetime Premium"
                                ps.developer -> "Developer Premium"
                                else -> "Premium is active"
                            },
                            color = PremGoldLight,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            when {
                                ps.lifetime -> "Premium is yours forever. Thank you for supporting HolidayLink."
                                ps.developer -> "Premium features are enabled on developer accounts automatically."
                                else -> "Active until ${premiumUntilText(ps.until)}. Paying again adds more time on top."
                            },
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                        if (ps.giftFrom.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Gifted by ${ps.giftFrom}",
                                color = PremGoldLight,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                }

                // ---- your premium style: name effect + status ring
                if (premium && uid.isNotBlank()) {
                    SectionLabel("YOUR PREMIUM STYLE")
                    Spacer(Modifier.height(6.dp))
                    PremiumStyleChooser(uid)
                    Spacer(Modifier.height(18.dp))
                }

                // ---- features
                SectionLabel("WHAT YOU GET")
                Spacer(Modifier.height(6.dp))
                PremiumFeatureRow(
                    icon = Icons.Default.Palette,
                    title = "Premium app icons",
                    subtitle = "Unlock the Gold, Aurora and Neon HolidayLink logos for your home screen.",
                    tint1 = Color(0xFFF7B733),
                    tint2 = Color(0xFFFC4A1A)
                )
                PremiumFeatureRow(
                    icon = Icons.Default.Star,
                    title = "Premium stickers",
                    subtitle = "Send exclusive animated stickers and packs made for Premium members.",
                    tint1 = Color(0xFF8E2DE2),
                    tint2 = Color(0xFF4A00E0)
                )
                PremiumFeatureRow(
                    icon = Icons.Default.WorkspacePremium,
                    title = "Premium badge",
                    subtitle = "A gold badge shows next to your name on your profile, in chats and in contact lists.",
                    tint1 = Color(0xFF43CEA2),
                    tint2 = Color(0xFF185A9D)
                )
                PremiumFeatureRow(
                    icon = Icons.Default.Brush,
                    title = "Premium themes & backgrounds",
                    subtitle = "Unlock exclusive chat bubble themes and animated chat backgrounds.",
                    tint1 = Color(0xFF7B4397),
                    tint2 = Color(0xFFDC2430)
                )
                PremiumFeatureRow(
                    icon = Icons.Default.AutoAwesome,
                    title = "Name effects & status ring",
                    subtitle = "Give your name a gradient and your profile photo a glowing ring.",
                    tint1 = Color(0xFF36D1DC),
                    tint2 = Color(0xFF5B86E5)
                )
                PremiumFeatureRow(
                    icon = Icons.Default.Upload,
                    title = "Bigger uploads",
                    subtitle = "Send files up to 500 MB instead of 200 MB, and voice status up to 5 minutes.",
                    tint1 = Color(0xFF11998E),
                    tint2 = Color(0xFF38EF7D)
                )
                PremiumFeatureRow(
                    icon = Icons.Default.PhotoCamera,
                    title = "Animated avatar & live banner",
                    subtitle = "Use a GIF as your profile photo and a live video banner up to 60 seconds.",
                    tint1 = Color(0xFFFC5C7D),
                    tint2 = Color(0xFF6A82FB)
                )
                PremiumFeatureRow(
                    icon = Icons.Default.Animation,
                    title = "More logos & splash styles",
                    subtitle = "Unlock the Sunset and Emerald app icons plus exclusive splash screens.",
                    tint1 = Color(0xFFF7971E),
                    tint2 = Color(0xFFFFD200)
                )
                PremiumFeatureRow(
                    icon = Icons.Default.SupportAgent,
                    title = "Priority support",
                    subtitle = "Your support messages jump to the front of the queue and get answered first.",
                    tint1 = Color(0xFF00B4DB),
                    tint2 = Color(0xFF0083B0)
                )
                PremiumFeatureRow(
                    icon = Icons.Default.CardGiftcard,
                    title = "Gift Premium",
                    subtitle = "Send HolidayLink Premium to a friend as a gift straight from their profile.",
                    tint1 = Color(0xFFFF512F),
                    tint2 = Color(0xFFDD2476)
                )
                PremiumFeatureRow(
                    icon = Icons.Default.Favorite,
                    title = "Support HolidayLink",
                    subtitle = "Your payment keeps HolidayLink running, ad-free and improving for everyone.",
                    tint1 = Color(0xFFFF5F6D),
                    tint2 = Color(0xFFFFC371)
                )

                Spacer(Modifier.height(14.dp))
                SectionLabel("PRIORITY SUPPORT")
                Spacer(Modifier.height(6.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                        .clickable { supportOpen = true }
                        .padding(14.dp)
                ) {
                    Text(
                        if (premium) "You jump to the front of the queue" else "Priority support with Premium",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (premium) "Send us a message and we reply as soon as possible."
                        else "Premium members get their support messages answered first.",
                        color = PremSub,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(PremGold.copy(alpha = 0.18f))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text("Contact support", color = PremGoldLight, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }

                // ---- plans
                if (!premiumState?.lifetime.orFalse() && !premiumState?.developer.orFalse()) {
                    Spacer(Modifier.height(14.dp))
                    SectionLabel(if (premium) "EXTEND YOUR PREMIUM" else "CHOOSE YOUR PLAN")
                    Spacer(Modifier.height(6.dp))
                    if (plans.isEmpty()) {
                        Text(
                            "Plans could not be loaded. Check your internet and tap Refresh.",
                            color = PremSub,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                    plans.forEach { plan ->
                        PlanCard(
                            plan = plan,
                            selected = plan.id == selectedId,
                            onClick = { selectedId = plan.id; error = "" }
                        )
                    }
                    Spacer(Modifier.height(12.dp))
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
                            cursorColor = PremGold,
                            focusedBorderColor = PremGold,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.28f),
                            focusedLabelColor = PremGold,
                            unfocusedLabelColor = Color.White.copy(alpha = 0.6f),
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (error.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(error, color = Color(0xFFFF8A80), fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                if (notice.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(notice, color = Color(0xFF7BE0A3), fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "All prices are in Ugandan Shillings (UGX). You approve the payment on your phone. " +
                        "A longer plan costs less per day — discounts are applied automatically.",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    if (supportOpen) {
        AlertDialog(
            onDismissRequest = { supportOpen = false },
            title = { Text("Priority support") },
            text = {
                SupportForm(uid = uid, premium = premium) { reply -> notice = reply }
            },
            confirmButton = {
                TextButton(onClick = { supportOpen = false }) { Text("Close") }
            }
        )
    }
}

private fun Boolean?.orFalse(): Boolean = this == true

private fun premiumUntilText(until: Long): String =
    SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(until))

private fun periodText(plan: PremiumPlan): String = when {
    plan.lifetime -> "Pay once · forever"
    plan.days > 0 && plan.days % 365 == 0 -> {
        val y = plan.days / 365
        "Billed for $y ${if (y == 1) "year" else "years"}"
    }
    plan.days > 0 && plan.days % 30 == 0 -> {
        val m = plan.days / 30
        "Billed for $m ${if (m == 1) "month" else "months"}"
    }
    plan.days == 7 -> "Billed for 1 week"
    plan.days > 0 -> "Billed for ${plan.days} days"
    else -> "One payment"
}

private fun perDayText(plan: PremiumPlan): String {
    if (plan.lifetime || plan.days <= 0) return "One payment"
    val perDay = Math.round(plan.price.toDouble() / plan.days).toLong().coerceAtLeast(1L)
    return "about ${ugx(perDay)} / day"
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        color = PremGold,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp)
    )
}

@Composable
private fun HeroGlowAndCrown() {
    val transition = rememberInfiniteTransition(label = "premiumCrown")
    val rotation by transition.animateFloat(
        initialValue = -24f,
        targetValue = 24f,
        animationSpec = infiniteRepeatable(tween(4200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "rotation"
    )
    val floatY by transition.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Reverse),
        label = "float"
    )
    val twinkle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Reverse),
        label = "twinkle"
    )
    Box(contentAlignment = Alignment.Center) {
        // soft gold glow
        Canvas(Modifier.size(240.dp)) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x66F5C443), Color(0x22F5C443), Color.Transparent),
                    center = center,
                    radius = size.minDimension / 2f
                ),
                radius = size.minDimension / 2f
            )
        }
        // a few twinkling dots around the crown
        Canvas(Modifier.size(210.dp)) {
            val pts = listOf(
                Triple(0.16f, 0.24f, 0.0f),
                Triple(0.82f, 0.20f, 1.7f),
                Triple(0.10f, 0.66f, 3.1f),
                Triple(0.88f, 0.62f, 4.4f),
                Triple(0.30f, 0.10f, 2.4f),
                Triple(0.70f, 0.86f, 5.2f)
            )
            pts.forEach { (fx, fy, phase) ->
                val a = 0.25f + 0.65f * ((sin(twinkle * 6.2832f + phase) + 1f) / 2f)
                drawCircle(
                    color = PremGoldLight.copy(alpha = a),
                    radius = 2.2.dp.toPx(),
                    center = Offset(size.width * fx, size.height * fy)
                )
            }
        }
        Crown3D(
            Modifier
                .size(140.dp)
                .graphicsLayer {
                    rotationY = rotation
                    translationY = floatY
                    cameraDistance = 16f * density
                }
        )
    }
}

@Composable
private fun Crown3D(modifier: Modifier = Modifier) {
    val crown = remember { buildCrownPath() }
    Canvas(modifier) {
        // soft shadow under the crown so it sits in space
        drawOval(
            color = Color(0x66000000),
            topLeft = Offset(size.width * 0.24f, size.height * 0.86f),
            size = Size(size.width * 0.52f, size.height * 0.09f)
        )
        val s = size.minDimension / 72f
        scale(s, s, pivot = Offset.Zero) {
            drawPath(
                path = crown,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFFFF6C8), PremGoldLight, PremGold, PremGoldDeep, Color(0xFFA9700A)),
                    start = Offset(4f, 4f),
                    end = Offset(68f, 68f)
                )
            )
        }
    }
}

/** Telegram's crown outline (res/raw/filled_crown_on.svg, viewBox 72x72), parsed once into a Path. */
private fun buildCrownPath(): Path {
    val p = Path()
    val n = CROWN_SVG_PATH
    var i = 0
    fun skipSep() {
        while (i < n.length && (n[i] == ' ' || n[i] == ',' || n[i] == '\n' || n[i] == '\t')) i++
    }
    fun num(): Float {
        skipSep()
        val start = i
        if (i < n.length && (n[i] == '-' || n[i] == '+')) i++
        while (i < n.length && (n[i].isDigit() || n[i] == '.')) i++
        return n.substring(start, i).toFloatOrNull() ?: 0f
    }
    while (true) {
        skipSep()
        if (i >= n.length) break
        val c = n[i]
        i++
        when (c) {
            'M' -> p.moveTo(num(), num())
            'L' -> p.lineTo(num(), num())
            'C' -> {
                val x1 = num(); val y1 = num()
                val x2 = num(); val y2 = num()
                val x = num(); val y = num()
                p.cubicTo(x1, y1, x2, y2, x, y)
            }
            'Z', 'z' -> p.close()
            else -> {}
        }
    }
    return p
}

@Composable
private fun PremiumFeatureRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint1: Color,
    tint2: Color
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(tint1, tint2))),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(subtitle, color = PremSub, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun PlanCard(plan: PremiumPlan, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(shape)
            .background(if (selected) PremGold.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.05f))
            .border(if (selected) 2.dp else 1.dp, if (selected) PremGold else Color.White.copy(alpha = 0.14f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (selected) PremGold else Color.Transparent)
                .border(2.dp, if (selected) PremGold else Color.White.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) Icon(Icons.Default.Check, null, tint = PremInk, modifier = Modifier.size(14.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(plan.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (plan.discount > 0) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "-${plan.discount}%",
                        color = PremInk,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Brush.horizontalGradient(listOf(Color(0xFFFFE082), PremGold)))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(periodText(plan), color = PremSub, fontSize = 12.sp)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(ugx(plan.price), color = PremGoldLight, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(perDayText(plan), color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
        }
    }
}

private const val CROWN_SVG_PATH =
    "M14.6473794,53.5 L15.4179188,56.629413 C15.8990136,58.5956032 16.710844,60.0821321 17.8534101,61.0889997 " +
        "C18.9959762,62.0958674 20.6037454,62.5993012 22.6767178,62.5993012 L49.3436561,62.5993012 " +
        "C51.4163568,62.5993012 53.0235827,62.0998068 54.1653339,61.1008181 C55.307085,60.1018294 56.1202737,58.611361 56.6048999,56.629413 " +
        "L57.3729944,53.5 L14.6473794,53.5 Z M13.7733408,48.248019 L58.2938929,48.248019 L62.8527479,24.7014173 " +
        "L60.3451332,23.3398639 L49.2267101,36.2899039 C48.5212313,36.7971413 47.9385389,36.7074849 47.4786329,36.0209349 " +
        "L36.8357358,15.181954 L35.2107167,15.1346807 L24.5148475,36.0637254 C24.3162702,36.3598629 24.0889659,36.5401944 23.8329343,36.6047198 " +
        "C23.5769028,36.6692452 23.2519398,36.5629481 22.8580451,36.2858286 L11.9331737,23.4560095 L9.12198849,24.4646431 " +
        "L13.7733408,48.248019 Z M10.0701879,29.5098486 C11.1972699,29.5098486 12.2175928,29.2367364 13.1311567,28.6905121 " +
        "C14.0447206,28.1442878 14.7745802,27.4103965 15.3207355,26.4888382 C15.8668908,25.56728 16.1399684,24.5428886 16.1399684,23.4156642 " +
        "C16.1399684,22.3213138 15.8668908,21.3134273 15.3207355,20.3920049 C14.7745802,19.4705825 14.0447206,18.7366912 13.1311567,18.190331 " +
        "C12.2175928,17.6439708 11.1972699,17.3707908 10.0701879,17.3707908 C8.96022004,17.3707908 7.94410771,17.6439708 7.02185097,18.190331 " +
        "C6.09959422,18.7366912 5.36538821,19.466643 4.81923292,20.3801866 C4.27307764,21.2937301 4,22.305556 4,23.4156642 " +
        "C4,24.5428886 4.27701659,25.56728 4.83104976,26.4888382 C5.38508294,27.4103965 6.11928895,28.1442878 7.0336678,28.6905121 " +
        "C7.94804666,29.2367364 8.96022004,29.5098486 10.0701879,29.5098486 Z M36.0220038,19.1390579 C37.1317,19.1390579 38.1433301,18.8658778 39.056894,18.3195176 " +
        "C39.9704579,17.7731574 40.7003175,17.0387907 41.2464728,16.1164174 C41.7926281,15.194044 42.0657057,14.1700602 42.0657057,13.0444659 " +
        "C42.0657057,11.9503872 41.7926281,10.9425686 41.2464728,10.0210104 C40.7003175,9.0994521 39.9704579,8.3655608 39.056894,7.81933648 " +
        "C38.1433301,7.27311216 37.1317,7 36.0220038,7 C34.8946502,7 33.8703204,7.27311216 32.9490144,7.81933648 " +
        "C32.0277085,8.3655608 31.2939099,9.09551266 30.7476188,10.009192 C30.2013277,10.9228714 29.9281821,11.9346294 29.9281821,13.0444659 " +
        "C29.9281821,14.1700602 30.2052666,15.194044 30.7594356,16.1164174 C31.3136046,17.0387907 32.0513421,17.7731574 32.9726481,18.3195176 " +
        "C33.8939541,18.8658778 34.9104059,19.1390579 36.0220038,19.1390579 Z M61.9090307,29.5098486 C63.0189986,29.5098486 64.0346356,29.2367364 64.9559415,28.6905121 " +
        "C65.8772475,28.1442878 66.6149171,27.4103965 67.1689502,26.4888382 C67.7229834,25.56728 68,24.5428886 68,23.4156642 " +
        "C68,22.305556 67.7269224,21.2937301 67.1807671,20.3801866 C66.6346118,19.466643 65.9008133,18.7366912 64.9793715,18.190331 " +
        "C64.0579297,17.6439708 63.0344828,17.3707908 61.9090307,17.3707908 C60.7977045,17.3707908 59.7852595,17.6439708 58.8716956,18.190331 " +
        "C57.9581317,18.7366912 57.2282042,19.4705825 56.6819131,20.3920049 C56.135622,21.3134273 55.8624764,22.3213138 55.8624764,23.4156642 " +
        "C55.8624764,24.5428886 56.135622,25.56728 56.6819131,26.4888382 C57.2282042,27.4103965 57.9581317,28.1442878 58.8716956,28.6905121 " +
        "C59.7852595,29.2367364 60.7977045,29.5098486 61.9090307,29.5098486 Z"
