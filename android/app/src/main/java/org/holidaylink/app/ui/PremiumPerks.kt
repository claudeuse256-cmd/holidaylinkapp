package org.holidaylink.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.holidaylink.app.net.FirebaseBackend
import org.holidaylink.app.net.MonetiseApi
import org.holidaylink.app.net.MonetiseStore
import org.holidaylink.app.net.PremiumPlan
import org.holidaylink.app.net.UserLook
import org.holidaylink.app.net.ugx
import org.holidaylink.app.net.userMessage

/** One premium look choice: [id] is what the server stores, "" means none. */
data class LookOption(val id: String, val label: String)

/**
 * Premium looks (name effects and status rings) for every account that has one.
 *
 * Fed by [MonetiseStore] from the server's /monetise/effects list and the account's own cached
 * status, so names and avatars pick their effect straight from memory without a network call.
 */
object PremiumLooks {

    private val looks = mutableStateMapOf<String, UserLook>()

    val nameEffects: List<LookOption> = listOf(
        LookOption("", "None"),
        LookOption("gold", "Gold"),
        LookOption("aurora", "Aurora"),
        LookOption("sunset", "Sunset"),
        LookOption("emerald", "Emerald"),
        LookOption("ice", "Ice")
    )

    val statusRings: List<LookOption> = listOf(
        LookOption("", "None"),
        LookOption("gold", "Gold"),
        LookOption("aurora", "Aurora"),
        LookOption("sunset", "Sunset"),
        LookOption("emerald", "Emerald"),
        LookOption("neon", "Neon")
    )

    fun apply(list: List<UserLook>) {
        looks.clear()
        list.forEach { l ->
            if (l.uid.isNotBlank() && (l.nameEffect.isNotBlank() || l.statusRing.isNotBlank())) looks[l.uid] = l
        }
    }

    fun nameEffectOf(uid: String?): String = if (uid.isNullOrBlank()) "" else looks[uid]?.nameEffect.orEmpty()

    fun ringOf(uid: String?): String = if (uid.isNullOrBlank()) "" else looks[uid]?.statusRing.orEmpty()

    fun nameColors(effect: String): List<Color>? = when (effect) {
        "gold" -> listOf(Color(0xFFFFE9A8), Color(0xFFF5C443), Color(0xFFD99A00))
        "aurora" -> listOf(Color(0xFF9BE7FF), Color(0xFFB388FF), Color(0xFFFF8AD8))
        "sunset" -> listOf(Color(0xFFFFD180), Color(0xFFFF7043), Color(0xFFFF4081))
        "emerald" -> listOf(Color(0xFFB9F6CA), Color(0xFF2EE59D), Color(0xFF00BFA5))
        "ice" -> listOf(Color(0xFFE3F2FD), Color(0xFF90CAF9), Color(0xFF64B5F6))
        else -> null
    }

    fun ringColors(ring: String): List<Color>? = when (ring) {
        "gold" -> listOf(Color(0xFFFFE082), Color(0xFFF5C443), Color(0xFFD99A00))
        "aurora" -> listOf(Color(0xFF64B5F6), Color(0xFF9575CD), Color(0xFFF06292))
        "sunset" -> listOf(Color(0xFFFFB74D), Color(0xFFFF7043), Color(0xFFEC407A))
        "emerald" -> listOf(Color(0xFF69F0AE), Color(0xFF00E676), Color(0xFF00BFA5))
        "neon" -> listOf(Color(0xFF18FFFF), Color(0xFF7C4DFF), Color(0xFFFF4081))
        else -> null
    }
}

/** Name text that picks up the account's premium name effect when it has one. */
@Composable
fun NameText(
    uid: String?,
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    textAlign: TextAlign? = null
) {
    val colors = PremiumLooks.nameColors(PremiumLooks.nameEffectOf(uid))
    if (colors == null) {
        Text(
            text = text,
            modifier = modifier,
            color = color,
            style = style,
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = overflow,
            textAlign = textAlign
        )
    } else {
        Text(
            text = text,
            modifier = modifier,
            color = Color.Unspecified,
            style = style.copy(brush = Brush.linearGradient(colors)),
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = overflow,
            textAlign = textAlign
        )
    }
}

/** Small dialog shown when a premium-only option is tapped without an active Premium plan. */
@Composable
fun PremiumLockDialog(
    title: String,
    body: String,
    onDismiss: () -> Unit,
    onOpenPremium: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onOpenPremium() }) { Text("Get Premium") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } }
    )
}

/**
 * "Your style": pick a premium name effect and status ring. Saves straight away and paints the
 * preview avatar and name with the same code the rest of the app uses.
 */
@Composable
fun PremiumStyleChooser(uid: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by MonetiseStore.status.collectAsState()
    val premium = status?.premiumActive() == true

    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    val effect = PremiumLooks.nameEffectOf(uid)
    val ring = PremiumLooks.ringOf(uid)
    val scheme = MaterialTheme.colorScheme

    fun save(nextEffect: String, nextRing: String) {
        if (saving || uid.isBlank()) return
        if (!premium) {
            error = "Name effects and status rings are part of HolidayLink Premium."
            return
        }
        saving = true
        error = ""
        message = ""
        scope.launch {
            MonetiseStore.savePerks(context, uid, nextEffect, nextRing)
                .onSuccess { message = "Style saved." }
                .onFailure { error = it.userMessage("Couldn't save your style. Check your internet.") }
            saving = false
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(scheme.surfaceContainerHigh)
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Avatar(name = "You", size = 52.dp, statusUserId = uid)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                NameText(
                    uid = uid,
                    text = "Your name",
                    color = scheme.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    if (premium) "This is how your name and photo ring look to others."
                    else "Unlock name effects and status rings with Premium.",
                    color = scheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
            if (saving) CircularProgressIndicator(Modifier.size(18.dp), color = scheme.primary, strokeWidth = 2.dp)
        }

        Spacer(Modifier.height(14.dp))
        Text("Name effect", color = scheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(PremiumLooks.nameEffects, key = { it.id.ifBlank { "none" } }) { opt ->
                val selected = opt.id == effect
                val colors = PremiumLooks.nameColors(opt.id)
                val shape = RoundedCornerShape(12.dp)
                Box(
                    Modifier
                        .clip(shape)
                        .background(if (selected) scheme.primary.copy(alpha = 0.14f) else scheme.surfaceContainerHigh)
                        .border(if (selected) 1.5.dp else 1.dp, if (selected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.6f), shape)
                        .clickable(enabled = !saving && !selected) { save(opt.id, ring) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    if (colors == null) {
                        Text(opt.label, color = scheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Text(
                            opt.label,
                            color = Color.Unspecified,
                            style = TextStyle(brush = Brush.linearGradient(colors), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("Status ring", color = scheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(PremiumLooks.statusRings, key = { it.id.ifBlank { "none" } }) { opt ->
                val selected = opt.id == ring
                val colors = PremiumLooks.ringColors(opt.id)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !saving && !selected) { save(effect, opt.id) }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .then(
                                if (colors != null) Modifier.border(3.dp, Brush.sweepGradient(colors), CircleShape)
                                else Modifier.border(2.dp, scheme.outline.copy(alpha = 0.6f), CircleShape)
                            )
                            .padding(4.dp)
                            .clip(CircleShape)
                            .background(scheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) scheme.primary
                                    else scheme.onSurface.copy(alpha = 0.22f)
                                )
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        opt.label,
                        color = if (selected) scheme.primary else scheme.onSurfaceVariant,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }

        if (error.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(error, color = scheme.error, fontSize = 12.sp)
        } else if (message.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(message, color = scheme.primary, fontSize = 12.sp)
        }
    }
}

/** Message box for Help & support; premium accounts are queued as priority on the server. */
@Composable
fun SupportForm(
    uid: String,
    premium: Boolean,
    modifier: Modifier = Modifier,
    onSent: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }

    Column(modifier) {
        if (premium) {
            Text(
                "Priority support: your message goes to the front of the queue.",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it.take(2000) },
            label = { Text("How can we help?") },
            placeholder = { Text("Describe the issue and what you were doing when it happened.") },
            minLines = 4,
            supportingText = { Text("${text.length}/2000") },
            modifier = Modifier.fillMaxWidth()
        )
        if (error.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (notice.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(notice, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                if (busy) return@Button
                val msg = text.trim()
                if (msg.length < 3) {
                    error = "Write a short message so we can help."
                    return@Button
                }
                error = ""
                notice = ""
                busy = true
                scope.launch {
                    MonetiseApi.sendSupport(context, uid, msg)
                        .onSuccess { reply ->
                            text = ""
                            notice = reply
                            onSent(reply)
                        }
                        .onFailure { error = it.userMessage("Couldn't send your message. Check your internet and try again.") }
                    busy = false
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Send message")
        }
    }
}

/** Full-screen Help & support page from Settings. */
@Composable
fun SupportScreen(onBack: () -> Unit) {
    val uid = FirebaseBackend.uid.orEmpty()
    val status by MonetiseStore.status.collectAsState()
    val premium = status?.premiumActive() == true
    val snackbar = remember { SnackbarHostState() }
    SettingsScaffold("Help & support", onBack, snackbar) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                if (premium) "You're a Premium member, so your message is marked priority and answered first."
                else "Tell us what went wrong and we'll get back to you. Premium members get priority support.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            SupportForm(uid = uid, premium = premium)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * Gift HolidayLink Premium to a friend. The giver pays with their own mobile money number and
 * the recipient's account gets the plan's time added the moment the payment is confirmed.
 */
@Composable
fun GiftPremiumDialog(
    toUid: String,
    toName: String,
    initialPhone: String,
    onDismiss: () -> Unit,
    onGifted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uid = FirebaseBackend.uid.orEmpty()
    val status by MonetiseStore.status.collectAsState()
    val plans = status?.plans.orEmpty()

    var selectedId by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf(initialPhone) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var pendingRef by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }

    LaunchedEffect(plans) {
        if (plans.isNotEmpty() && plans.none { it.id == selectedId }) {
            selectedId = (plans.filter { !it.lifetime }.maxByOrNull { it.discount } ?: plans.first()).id
        }
    }

    fun startPay() {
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
            val res = MonetiseApi.startPayment(context, uid, "gift", plan.id, p, toUid = toUid)
            busy = false
            res.onSuccess { started ->
                when {
                    started.free -> {
                        done = true
                        notice = "Gift sent — $toName now has HolidayLink Premium."
                        onGifted()
                    }
                    started.reference.isNotBlank() -> pendingRef = started.reference
                    else -> error = "Couldn't start the payment. Try again."
                }
            }.onFailure { error = it.userMessage("Couldn't start the payment. Check your internet.") }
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
                    done = true
                    notice = "Gift sent — $toName now has HolidayLink Premium."
                    onGifted()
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

    AlertDialog(
        onDismissRequest = { if (!busy && pendingRef.isBlank()) onDismiss() },
        title = { Text("Gift Premium to $toName") },
        text = {
            Column {
                when {
                    done -> {
                        Text(notice.ifBlank { "Gift sent." })
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "HolidayLink Premium is now active on their account.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    pendingRef.isNotBlank() -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Waiting for payment", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Check your phone and approve the payment prompt. The gift is delivered as soon as it goes through.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> {
                        Text(
                            "Choose a plan and pay with your own mobile money number. $toName receives the Premium time right away.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        if (plans.isEmpty()) {
                            Text("Plans could not be loaded. Check your internet and try again.", style = MaterialTheme.typography.bodySmall)
                        }
                        plans.forEach { plan ->
                            GiftPlanRow(plan = plan, selected = plan.id == selectedId) {
                                selectedId = plan.id
                                error = ""
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Mobile money number") },
                            placeholder = { Text("07XX XXX XXX") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            when {
                done -> TextButton(onClick = onDismiss) { Text("Done") }
                pendingRef.isNotBlank() -> {
                    TextButton(onClick = { pendingRef = ""; error = "" }) { Text("Cancel") }
                }
                else -> {
                    val plan = plans.firstOrNull { it.id == selectedId }
                    TextButton(
                        enabled = !busy && plan != null,
                        onClick = { startPay() }
                    ) { Text(if (busy) "Starting…" else if (plan != null) "Pay ${ugx(plan.price)}" else "Pay") }
                }
            }
        },
        dismissButton = {
            if (!done && pendingRef.isBlank()) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

@Composable
private fun GiftPlanRow(plan: PremiumPlan, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(shape)
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            )
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text(plan.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                if (plan.lifetime) "Forever" else "${plan.days} days",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(ugx(plan.price), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
    }
}
