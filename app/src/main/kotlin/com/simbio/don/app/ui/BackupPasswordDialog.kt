package com.simbio.don.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simbio.don.app.backup.BackupPassword
import com.simbio.don.app.ui.kit.Button
import com.simbio.don.app.ui.kit.TextButton
import com.simbio.don.app.ui.kit.WarnLine

/**
 * 백업 암호 (0.53) — PC에 보내는 백업을 잠그는 암호를 정하거나, 잠긴 백업을 되살릴 때 넣는다.
 * [set] = 정하기(두 번 넣음), false = 되살리기(한 번). [error] = 바깥에서 알려 준 문제(암호가 맞지 않음 등)
 */
@Composable
fun BackupPasswordForm(set: Boolean, error: String? = null, busy: Boolean = false, onCancel: () -> Unit, onDone: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (set) "백업 암호 정하기" else "백업 암호", fontSize = 18.sp, color = DonColors.Ink)
        Text(
            if (set) {
                "PC에 보내는 백업을 이 암호로 잠가요. PC·구글 드라이브에선 속을 못 읽어요. " +
                    "암호를 잊으면 그 백업은 아무도 못 풀어요 (Midas도, Helios도) — 폰 밖(종이 등)에 꼭 적어 두세요. " +
                    "바꾸면 그 뒤에 보내는 백업부터 새 암호로 잠겨요 (전에 보낸 건 예전 암호)."
            } else {
                "이 백업 파일은 잠겨 있어요. 백업을 보낼 때 정한 백업 암호를 넣어 주세요."
            },
            fontSize = 13.sp, color = DonColors.InkMuted,
        )
        OutlinedTextField(
            value = first,
            onValueChange = { first = it.take(64); problem = null },
            label = { Text(if (set) "백업 암호 (${com.simbio.don.app.backup.BackupCrypto.MIN_PASSWORD}자 이상)" else "백업 암호") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "백업 암호" },
        )
        if (set) OutlinedTextField(
            value = second,
            onValueChange = { second = it.take(64); problem = null },
            label = { Text("한 번 더") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "백업 암호 한 번 더" },
        )
        (problem ?: error)?.let { WarnLine(it) }
        Button(
            onClick = {
                val p = if (set) BackupPassword.problem(first, second) else if (first.isEmpty()) "암호를 넣어 주세요" else null
                if (p != null) problem = p else onDone(first)
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "푸는 중…" else if (set) "이 암호로 정하기" else "되살리기") }
        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("취소") }
    }
}

@Composable
fun BackupPasswordDialog(set: Boolean, error: String? = null, busy: Boolean = false, onCancel: () -> Unit, onDone: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        confirmButton = {},
        text = { BackupPasswordForm(set, error, busy, onCancel, onDone) },
    )
}
