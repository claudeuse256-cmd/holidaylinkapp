package org.holidaylink.app.ui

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
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.holidaylink.app.data.AppSettings
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.MonetiseApi
import org.holidaylink.app.net.MonetiseStore
import org.holidaylink.app.net.PremiumPlan
import org.holidaylink.app.net.ugx
import org.holidaylink.app.net.userMessage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

/**
 * HolidayLink Premium, laid out like Telegram's Premium page and coloured from the app theme:
 * a spinning 3D star hero, the plans right under the title, the feature list in a rounded card,
 * and a sticky subscribe bar at the bottom.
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
    val scheme = MaterialTheme.colorScheme
    val pageBg = scheme.background.copy(alpha = 1f)
    val barBg = scheme.surface.copy(alpha = 1f)
    val settings = AppSettings.state
    val animateStar = settings.animationsEnabled && !settings.performanceMode

    var selectedId by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf(initialPhone) }
    LaunchedEffect(initialPhone) { if (phone.isBlank() && initialPhone.isNotBlank()) phone = initialPhone }
    var paymentExpanded by remember { mutableStateOf(false) }
    var plansExpanded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var pendingRef by remember { mutableStateOf("") }
    var supportOpen by remember { mutableStateOf(false) }

    LaunchedEffect(plans) {
        if (plans.isNotEmpty() && plans.none { it.id == selectedId }) {
            val monthly = plans.firstOrNull {
                !it.lifetime && (it.days in 28..31 || it.label.contains("month", ignoreCase = true))
            }
            selectedId = (monthly ?: plans.filter { !it.lifetime }.maxByOrNull { it.discount } ?: plans.first()).id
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
            paymentExpanded = true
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
    val lifetimeOrDeveloper = premiumState?.lifetime.orFalse() || premiumState?.developer.orFalse()
    val canBuy = !busy && pendingRef.isBlank() && selectedPlan != null && !lifetimeOrDeveloper
    val btnMid = lerpColor(scheme.primary, scheme.tertiary, 0.4f)
    val onAccent = textOnColor(btnMid)
    val iconTint = textOnColor(scheme.primary)

    Box(Modifier.fillMaxSize().background(pageBg)) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        Text("HolidayLink Premium", fontWeight = FontWeight.Bold, color = scheme.onBackground)
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = scheme.onBackground)
                        }
                    },
                    actions = {
                        IconButton(onClick = { refreshAll() }) {
                            if (refreshing) {
                                CircularProgressIndicator(Modifier.size(18.dp), color = scheme.primary, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, "Refresh", tint = scheme.onBackground)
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
                        .background(barBg)
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    when {
                        pendingRef.isNotBlank() -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(18.dp), color = scheme.primary, strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                                Text("Waiting for payment", color = scheme.onSurface, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Check your phone and approve the payment prompt. Stay in the app — Premium turns on by itself once the payment goes through.",
                                color = scheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { checkNow() }) { Text("Check now", color = scheme.primary) }
                                TextButton(onClick = { pendingRef = ""; error = "" }) { Text("Cancel", color = scheme.onSurfaceVariant) }
                            }
                        }
                        lifetimeOrDeveloper -> {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(scheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (premiumState?.developer.orFalse()) "Developer Premium is active on this account"
                                    else "Lifetime Premium — nothing more to pay",
                                    color = scheme.onSurface,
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
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(scheme.primary, lerpColor(scheme.primary, scheme.tertiary, 0.75f))
                                        )
                                    )
                                    .clickable(enabled = canBuy) { buy() },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (busy) "Starting…"
                                    else (if (premium) "Extend for " else "Subscribe for ") +
                                        ugx(selectedPlan.price) + planPeriodPhrase(selectedPlan),
                                    color = onAccent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp)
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
            ) {
                // ---- hero: the uploaded 3D star spinning, with a soft glow behind it
                PremiumStar3D(
                    backgroundColor = pageBg,
                    colorA = scheme.primary,
                    colorB = scheme.tertiary,
                    animate = animateStar,
                    modifier = Modifier.fillMaxWidth().height(216.dp)
                )

                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                    Text(
                        if (premium) "You're a Premium member" else "HolidayLink Premium",
                        color = scheme.onBackground,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (premium) "Your Premium benefits are active. Extend any time to keep them going."
                        else "Go beyond the limits and unlock dozens of exclusive features by subscribing to HolidayLink Premium.",
                        color = scheme.onSurfaceVariant,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 20.sp,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // ---- current status
                    val ps = premiumState
                    if (premium && ps != null) {
                        Spacer(Modifier.height(18.dp))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(scheme.primary.copy(alpha = 0.12f))
                                .border(1.dp, scheme.primary.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Text(
                                when {
                                    ps.lifetime -> "Lifetime Premium"
                                    ps.developer -> "Developer Premium"
                                    else -> "Premium is active"
                                },
                                color = scheme.primary,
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
                                color = scheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                            if (ps.giftFrom.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Gifted by ${ps.giftFrom}",
                                    color = scheme.primary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    // ---- plans first, like Telegram's Premium page
                    if (!lifetimeOrDeveloper) {
                        Spacer(Modifier.height(18.dp))
                        if (plans.isEmpty()) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(scheme.surfaceContainerHigh)
                                    .padding(16.dp)
                            ) {
                                Text(
                                    "Plans could not be loaded. Check your internet and tap Refresh.",
                                    color = scheme.onSurfaceVariant,
                                    fontSize = 13.sp
                                )
                            }
                        } else {
                            val shownPlan = selectedPlan
                            val plansOpen = plansExpanded || shownPlan == null
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(scheme.surfaceContainerHigh)
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { plansExpanded = !plansExpanded }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(if (shownPlan != null) scheme.primary else Color.Transparent)
                                            .border(2.dp, if (shownPlan != null) scheme.primary else scheme.outline, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (shownPlan != null) {
                                            Icon(Icons.Default.Check, null, tint = iconTint, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                shownPlan?.label ?: "Choose a plan",
                                                color = scheme.onSurface,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 18.sp
                                            )
                                            if (shownPlan != null && shownPlan.discount > 0) {
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    "-${shownPlan.discount}%",
                                                    color = iconTint,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(scheme.primary)
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(3.dp))
                                        val summary = when {
                                            shownPlan == null -> "Tap to see available plans"
                                            shownPlan.lifetime -> ugx(shownPlan.price) + " · one-time"
                                            else -> {
                                                val monthly = planMonthly(shownPlan)
                                                ugx(shownPlan.price) + planPeriodTiny(shownPlan) +
                                                    if (monthly != null && monthly != shownPlan.price) " · ${ugx(monthly)}/mo" else ""
                                            }
                                        }
                                        Text(
                                            summary,
                                            color = scheme.onSurfaceVariant,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        if (plansOpen) "Hide" else "Change",
                                        color = scheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        if (plansOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        if (plansOpen) "Collapse plans" else "Expand plans",
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                if (plansOpen) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(start = 54.dp, end = 16.dp)
                                            .height(1.dp)
                                            .background(scheme.outlineVariant.copy(alpha = 0.55f))
                                    )
                                    plans.forEachIndexed { index, plan ->
                                        PlanOptionRow(
                                            plan = plan,
                                            selected = plan.id == selectedId,
                                            accent = scheme.primary,
                                            onAccent = iconTint,
                                            onClick = {
                                                selectedId = plan.id
                                                error = ""
                                                plansExpanded = false
                                            }
                                        )
                                        if (index != plans.lastIndex) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 56.dp, end = 16.dp)
                                                    .height(1.dp)
                                                    .background(scheme.outlineVariant.copy(alpha = 0.55f))
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            // Payment details stay tucked away until needed; Subscribe expands this row
                            // automatically if the saved number is missing.
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(scheme.surfaceContainerHigh)
                                    .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { paymentExpanded = !paymentExpanded }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Mobile money",
                                            color = scheme.onSurface,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            if (phone.isBlank()) "Enter the number you will pay with"
                                            else "Paying from ${phone.trim()}",
                                            color = scheme.onSurfaceVariant,
                                            fontSize = 12.sp,
                                            maxLines = 1
                                        )
                                    }
                                    Text(
                                        when {
                                            paymentExpanded -> "Hide"
                                            phone.isBlank() -> "Add number"
                                            else -> "Change"
                                        },
                                        color = scheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        if (paymentExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        if (paymentExpanded) "Collapse payment details" else "Expand payment details",
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                if (paymentExpanded) {
                                    Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                                        OutlinedTextField(
                                            value = phone,
                                            onValueChange = { phone = it },
                                            label = { Text("Mobile money number") },
                                            placeholder = { Text("07XX XXX XXX") },
                                            singleLine = true,
                                            shape = RoundedCornerShape(14.dp),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            "You will get a payment prompt on your phone after tapping Subscribe.",
                                            color = scheme.onSurfaceVariant,
                                            fontSize = 12.sp,
                                            lineHeight = 16.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (error.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(error, color = scheme.error, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                    if (notice.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(notice, color = scheme.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }

                    // ---- your premium style: name effect + status ring
                    if (premium && uid.isNotBlank()) {
                        Spacer(Modifier.height(20.dp))
                        SectionLabel("YOUR PREMIUM STYLE")
                        Spacer(Modifier.height(6.dp))
                        PremiumStyleChooser(uid)
                    }

                    // ---- features card
                    Spacer(Modifier.height(20.dp))
                    SectionLabel("WHAT YOU GET")
                    Spacer(Modifier.height(6.dp))
                    val features = listOf(
                        FeatureInfo(Icons.Default.Palette, "Premium app icons", "Unlock the Gold, Aurora and Neon HolidayLink logos for your home screen."),
                        FeatureInfo(Icons.Default.Star, "Premium stickers", "Send exclusive animated stickers and packs made for Premium members."),
                        FeatureInfo(Icons.Default.WorkspacePremium, "Premium badge", "A gold badge shows next to your name on your profile, in chats and in contact lists."),
                        FeatureInfo(Icons.Default.Brush, "Premium themes & backgrounds", "Unlock exclusive chat bubble themes and animated chat backgrounds."),
                        FeatureInfo(Icons.Default.AutoAwesome, "Name effects & status ring", "Give your name a gradient and your profile photo a glowing ring."),
                        FeatureInfo(Icons.Default.Upload, "Bigger uploads", "Send files up to 500 MB instead of 200 MB, and voice status up to 5 minutes."),
                        FeatureInfo(Icons.Default.PhotoCamera, "Animated avatar & live banner", "Use a GIF as your profile photo and a live video banner up to 60 seconds."),
                        FeatureInfo(Icons.Default.Animation, "More logos & splash styles", "Unlock the Sunset and Emerald app icons plus exclusive splash screens."),
                        FeatureInfo(Icons.Default.SupportAgent, "Priority support", "Your support messages jump to the front of the queue and get answered first."),
                        FeatureInfo(Icons.Default.CardGiftcard, "Gift Premium", "Send HolidayLink Premium to a friend as a gift straight from their profile."),
                        FeatureInfo(Icons.Default.Favorite, "Support HolidayLink", "Your payment keeps HolidayLink running, ad-free and improving for everyone.")
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(scheme.surfaceContainerHigh)
                    ) {
                        features.forEachIndexed { index, feature ->
                            PremiumFeatureRow(feature, scheme, iconTint)
                            if (index != features.lastIndex) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = 64.dp, end = 14.dp)
                                        .height(1.dp)
                                        .background(scheme.outlineVariant.copy(alpha = 0.55f))
                                )
                            }
                        }
                    }

                    // ---- priority support
                    Spacer(Modifier.height(18.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(scheme.surfaceContainerHigh)
                            .clickable { supportOpen = true }
                            .padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(scheme.primary.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.SupportAgent, null, tint = scheme.primary, modifier = Modifier.size(21.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (premium) "You jump to the front of the queue" else "Priority support with Premium",
                                    color = scheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    if (premium) "Send us a message and we reply as soon as possible."
                                    else "Premium members get their support messages answered first.",
                                    color = scheme.onSurfaceVariant,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(scheme.primary.copy(alpha = 0.14f))
                                .padding(horizontal = 14.dp, vertical = 9.dp)
                        ) {
                            Text("Contact support", color = scheme.primary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Text(
                        "All prices are in Ugandan Shillings (UGX). You approve the payment on your phone. " +
                            "A longer plan costs less per day — discounts are applied automatically.",
                        color = scheme.onSurfaceVariant.copy(alpha = 0.75f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 17.sp,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(18.dp))
                }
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

private data class FeatureInfo(val icon: ImageVector, val title: String, val sub: String)

private fun Boolean?.orFalse(): Boolean = this == true

private fun premiumUntilText(until: Long): String =
    SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(until))

/** Blends two Compose colours; keeps the Premium page in the app's own theme palette. */
private fun lerpColor(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * k,
        green = a.green + (b.green - a.green) * k,
        blue = a.blue + (b.blue - a.blue) * k,
        alpha = 1f
    )
}

private fun textOnColor(bg: Color): Color =
    if (bg.luminance() < 0.4f) Color.White else Color(0xFF0B1220)

private fun planPeriodShort(plan: PremiumPlan): String = when {
    plan.lifetime -> ""
    plan.days > 0 && plan.days % 365 == 0 -> {
        val y = plan.days / 365
        if (y == 1) "/year" else "/$y years"
    }
    plan.days > 0 && plan.days % 30 == 0 -> {
        val m = plan.days / 30
        if (m == 1) "/month" else "/$m months"
    }
    plan.days == 7 -> "/week"
    plan.days > 0 -> "/${plan.days} days"
    else -> ""
}

private fun planPeriodTiny(plan: PremiumPlan): String = when {
    plan.lifetime -> ""
    plan.days > 0 && plan.days % 365 == 0 -> {
        val y = plan.days / 365
        if (y == 1) "/yr" else "/${y}yr"
    }
    plan.days > 0 && plan.days % 30 == 0 -> {
        val m = plan.days / 30
        if (m == 1) "/mo" else "/${m}mo"
    }
    plan.days == 7 -> "/wk"
    plan.days > 0 -> "/${plan.days}d"
    else -> ""
}

private fun planPeriodPhrase(plan: PremiumPlan): String = when {
    plan.lifetime -> " once"
    plan.days > 0 && plan.days % 365 == 0 -> {
        val y = plan.days / 365
        if (y == 1) " per year" else " per $y years"
    }
    plan.days > 0 && plan.days % 30 == 0 -> {
        val m = plan.days / 30
        if (m == 1) " per month" else " per $m months"
    }
    plan.days == 7 -> " per week"
    plan.days > 0 -> " for ${plan.days} days"
    else -> ""
}

private fun planOriginalPrice(plan: PremiumPlan): Long {
    if (plan.discount <= 0 || plan.discount >= 100) return plan.price
    return (plan.price * 100.0 / (100 - plan.discount)).roundToLong()
}

private fun planMonthly(plan: PremiumPlan): Long? {
    if (plan.lifetime || plan.days <= 0) return null
    return (plan.price * 30.4375 / plan.days).roundToLong().coerceAtLeast(1L)
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.primary,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp)
    )
}

@Composable
private fun PlanOptionRow(
    plan: PremiumPlan,
    selected: Boolean,
    accent: Color,
    onAccent: Color,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val original = planOriginalPrice(plan)
    val monthly = planMonthly(plan)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (selected) accent else Color.Transparent)
                .border(2.dp, if (selected) accent else scheme.outline, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (selected) Icon(Icons.Default.Check, null, tint = onAccent, modifier = Modifier.size(15.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(plan.label, color = scheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                if (plan.discount > 0) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "-${plan.discount}%",
                        color = onAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(accent)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (original > plan.price) {
                    Text(
                        ugx(original),
                        color = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                        fontSize = 13.sp,
                        textDecoration = TextDecoration.LineThrough
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    ugx(plan.price) + planPeriodShort(plan),
                    color = scheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            if (monthly != null) {
                Text(
                    ugx(monthly) + "/month",
                    color = if (selected) accent else scheme.onSurfaceVariant,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 13.sp
                )
            } else {
                Text(
                    if (plan.lifetime) "One time" else "",
                    color = scheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun PremiumFeatureRow(info: FeatureInfo, scheme: androidx.compose.material3.ColorScheme, onAccent: Color) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(Brush.linearGradient(listOf(scheme.primary, lerpColor(scheme.primary, scheme.tertiary, 0.75f)))),
            contentAlignment = Alignment.Center
        ) {
            Icon(info.icon, contentDescription = null, tint = onAccent, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(info.title, color = scheme.onSurface, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.height(1.dp))
            Text(info.sub, color = scheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}
