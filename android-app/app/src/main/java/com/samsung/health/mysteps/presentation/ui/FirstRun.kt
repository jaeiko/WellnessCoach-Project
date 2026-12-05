package com.samsung.health.mysteps.presentation.ui

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.*
import com.samsung.health.mysteps.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

internal fun normalizedPhone(raw: String): String? {
    val text = raw.trim().replace(Regex("[ ()-]"), "")
    val number = if (text.startsWith("010")) "+82" + text.drop(1) else text
    val pattern = if (number.startsWith("+82")) Regex("\\+8210[0-9]{8}") else Regex("\\+[1-9][0-9]{7,14}")
    return number.takeIf(pattern::matches)
}

private fun phoneError(error: Exception): String = when {
    error is FirebaseAuthUserCollisionException -> "이 번호에 이미 다른 계정이 있어요. 지금 기기의 기록을 보존했어요. 기존 계정에 연결한 번호를 확인해 주세요."
    error is FirebaseTooManyRequestsException -> "문자 요청이 많았어요. 잠시 뒤 다시 시도해 주세요."
    error is FirebaseAuthInvalidCredentialsException -> "인증번호가 맞는지 확인해 주세요. 시간이 지났다면 새 문자를 받아 주세요."
    error is FirebaseAuthException && error.errorCode == "ERROR_OPERATION_NOT_ALLOWED" -> "지금은 문자 인증을 열 수 없어요. 잠시 뒤 다시 시도해 주세요."
    else -> "인증을 마치지 못했어요. 번호와 연결 상태를 확인하고 다시 시도해 주세요."
}

@Composable
fun FirstRun(activity: Activity, phoneVerified: Boolean, healthGranted: Boolean, connect: () -> Unit, verified: (String) -> Unit, finish: (Boolean) -> Unit) {
    val auth = remember { FirebaseAuth.getInstance() }
    val scope = rememberCoroutineScope()
    var number by rememberSaveable { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var verificationId by rememberSaveable { mutableStateOf<String?>(null) }
    var deadline by rememberSaveable { mutableLongStateOf(0L) }
    var seconds by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    var revision by rememberSaveable { mutableIntStateOf(0) }
    var force by remember { mutableStateOf<PhoneAuthProvider.ForceResendingToken?>(null) }
    LaunchedEffect(deadline) {
        do {
            seconds = ((deadline - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(0).toInt()
            if (seconds > 0) delay(500)
        } while (seconds > 0)
    }
    fun confirm(credential: PhoneAuthCredential) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try {
                val current = auth.currentUser
                if (current == null) auth.signInWithCredential(credential).await()
                else if (current.phoneNumber.isNullOrBlank()) current.linkWithCredential(credential).await()
                val signedIn=checkNotNull(auth.currentUser)
                check(!signedIn.phoneNumber.isNullOrBlank())
                verified(signedIn.uid)
                code = ""; number = ""; verificationId = null
            } catch (e: Exception) { error = phoneError(e) }
            finally { busy = false }
        }
    }
    fun request() {
        val valid = normalizedPhone(number) ?: run { error = "휴대폰 번호를 확인해 주세요. 해외 번호는 국가번호도 입력해 주세요."; return }
        val attempt = ++revision
        busy = true; error = ""; code = ""
        auth.setLanguageCode("ko")
        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                if (attempt == revision) { busy = false; confirm(credential) }
            }
            override fun onVerificationFailed(e: FirebaseException) {
                if (attempt == revision) { busy = false; error = phoneError(e) }
            }
            override fun onCodeSent(id: String, resending: PhoneAuthProvider.ForceResendingToken) {
                if (attempt == revision) {
                    verificationId = id; force = resending; busy = false
                    deadline = System.currentTimeMillis() + 60000
                }
            }
        }
        try {
            val options = PhoneAuthOptions.newBuilder(auth).setPhoneNumber(valid)
                .setTimeout(60L, TimeUnit.SECONDS).setActivity(activity).setCallbacks(callbacks)
            force?.let { options.setForceResendingToken(it) }
            PhoneAuthProvider.verifyPhoneNumber(options.build())
        } catch (e: Exception) { busy=false; error=phoneError(e) }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal=28.dp, vertical=28.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.brand_mark),null,Modifier.size(48.dp))
            Text(if (phoneVerified) "건강 앱을 연결할까요?" else "휴대폰 번호로 시작해요",style=MaterialTheme.typography.headlineSmall)
            if (phoneVerified) {
                Text("삼성 헬스 또는 헬스 커넥트에서 함께 볼 항목을 고르세요. 워치가 없어도 휴대폰에 있는 기록을 쓸 수 있어요.")
                if (healthGranted) Text("읽을 수 있는 건강 항목이 있어요.")
                Button(onClick=connect) { Text(if (healthGranted) "연결한 항목 확인" else "건강 앱 연결") }
                if (healthGranted) Button(onClick={finish(true)}) { Text("채팅 시작") }
                if (!healthGranted) Text("원하는 항목 하나를 허용하면 채팅을 시작할 수 있어요. 기록 전송은 따로 선택해요.")
            } else {
                Text("인증 문자를 받으면 같은 번호로 다시 로그인할 수 있어요. Google Firebase가 인증과 부정 사용 방지를 위해 번호를 처리해요.")
                OutlinedTextField(value=number,onValueChange={number=it.take(25)},label={Text("휴대폰 번호")},
                    placeholder={Text("010 1234 5678")},enabled=verificationId==null && !busy,singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone))
                if (verificationId != null) {
                    OutlinedTextField(value=code,onValueChange={code=it.filter(Char::isDigit).take(6)},label={Text("문자로 받은 6자리")},singleLine=true,
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword))
                    Button(enabled=!busy && code.length==6,onClick={verificationId?.let { confirm(PhoneAuthProvider.getCredential(it,code)) }}) { Text("번호 확인") }
                    TextButton(enabled=!busy && seconds==0,onClick=::request) { Text(if(seconds>0) "문자 다시 받기 ("+seconds+"초)" else "문자 다시 받기") }
                    TextButton(enabled=!busy,onClick={revision++;verificationId=null;force=null;code="";error=""}) { Text("번호 바꾸기") }
                } else Button(enabled=!busy && normalizedPhone(number)!=null,onClick=::request) { Text("인증 문자 받기") }
                if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if(error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error)
            }
        }
    }
}
