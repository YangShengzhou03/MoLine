package com.yangshengzhou.moline.ui.screen.mine

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.yangshengzhou.moline.R
import com.yangshengzhou.moline.ui.component.LeafGroupCard
import com.yangshengzhou.moline.ui.component.LeafSubPage
import com.yangshengzhou.moline.ui.theme.LeafRadius
import com.yangshengzhou.moline.ui.theme.LeafSpacing
import com.yangshengzhou.moline.ui.theme.LeafType

private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

/**
 * 登录页：账号 + 密码，输入校验以字段下方内联红字呈现。
 * 内测期账号只保存在本机，登录成功即回「我」页显示已登录状态。
 */
@Composable
fun LoginScreen(
    onLogin: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var account by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var accountError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var passwordVisible by remember { mutableStateOf(false) }

    fun submit() {
        val acc = account.trim()
        accountError = when {
            acc.isEmpty() -> context.getString(R.string.login_error_account)
            acc.contains('@') && !EMAIL_REGEX.matches(acc) ->
                context.getString(R.string.login_error_account_invalid)
            acc.length < 4 -> context.getString(R.string.login_error_account_invalid)
            else -> null
        }
        passwordError = when {
            password.isEmpty() -> context.getString(R.string.login_error_password)
            password.length < 4 -> context.getString(R.string.login_error_password_short)
            else -> null
        }
        if (accountError == null && passwordError == null) onLogin(acc)
    }

    LeafSubPage(title = stringResource(R.string.login_title), onBack = onBack, modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = LeafSpacing.ScreenH, vertical = 20.dp),
        ) {
            Text(
                text = stringResource(R.string.login_title),
                style = LeafType.PageTitle,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.login_subtitle),
                style = LeafType.Desc,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            LeafGroupCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stringResource(R.string.login_account),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = account,
                        onValueChange = {
                            account = it
                            if (accountError != null) accountError = null
                        },
                        placeholder = { Text(stringResource(R.string.login_account_hint)) },
                        singleLine = true,
                        isError = accountError != null,
                        shape = LeafRadius.Control,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (accountError != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = accountError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.login_password),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            if (passwordError != null) passwordError = null
                        },
                        placeholder = { Text(stringResource(R.string.login_password_hint)) },
                        singleLine = true,
                        isError = passwordError != null,
                        shape = LeafRadius.Control,
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = null,
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (passwordError != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = passwordError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = { submit() },
                        shape = LeafRadius.Control,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.login_button))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.login_hint),
                style = LeafType.Desc,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background),
            )
        }
    }
}
