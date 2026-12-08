package com.example.habithack

// AI-assisted revision: authentication UI, credential storage integration,
// initial loading states, localized labels, and browser error handling.
// Review and test these changes before submitting.

import android.os.Bundle
import android.content.ActivityNotFoundException
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.habithack.ui.theme.*
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import com.google.firebase.database.MutableData
import com.google.firebase.database.DatabaseError
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.ValueEventListener
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import java.time.LocalDate
import java.time.ZoneId
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlinx.coroutines.delay
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.navigation.compose.currentBackStackEntryAsState

// Use the same field styling on each screen, with a different accent color.
@Composable
private fun habitFieldColors(accent: Color): TextFieldColors {
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = accent,
        unfocusedBorderColor = accent.copy(alpha = 0.65f),
        focusedLabelColor = accent,
        cursorColor = accent,
        focusedContainerColor = Color.White,
        unfocusedContainerColor = Color.White.copy(alpha = 0.7f)
    )
}

object FirebaseHelper {
    private fun errorText(resourceId: Int): String {
        return FirebaseApp.getInstance().applicationContext.getString(resourceId)
    }

    fun userRef(uid: String): DatabaseReference {
        return FirebaseDatabase.getInstance().getReference("users").child(uid)
    }

    fun addHabit(uid: String, name: String, frequency: String, goal: Int, onError: (String) -> Unit) {
        val reference = userRef(uid).child("habits").push()
        val id = reference.key ?: run {
            onError(errorText(R.string.hh_save_failed))
            return
        }
        val habit = Habit(id = id, name = name, frequency = frequency, goal = goal)
        reference.setValue(habit).addOnFailureListener { onError(errorText(R.string.hh_save_failed)) }
    }

    fun completeHabit(uid: String, habit: Habit, onError: (String) -> Unit) {
        val key = periodKey(habit)
    // Transaction prevents losing counts if a user taps on multiple devices.
    userRef(uid).child("habits").child(habit.id).child("completions").child(key)
    .runTransaction(object : Transaction.Handler {
        override fun doTransaction(currentData: MutableData): Transaction.Result {
            val previous = (currentData.value as? Number)?.toInt() ?: 0
            if (previous >= habit.goal) return Transaction.abort()
            currentData.value = previous + 1
            return Transaction.success(currentData)
        }
        override fun onComplete(error: DatabaseError?, committed: Boolean, currentData: com.google.firebase.database.DataSnapshot?) {
            if (error != null) onError(error.message)
        }
    })
}

    fun deleteHabit(uid: String, id: String, onError: (String) -> Unit) {
        userRef(uid).child("habits").child(id).removeValue()
            .addOnFailureListener { onError(errorText(R.string.hh_delete_failed)) }
    }

    fun addHobby(uid: String, name: String, goalMinutes: Int, milestone: String, onError: (String) -> Unit) {
        val reference = userRef(uid).child("hobbies").push()
        val id = reference.key ?: run {
            onError(errorText(R.string.hh_save_failed))
            return
        }
        reference.setValue(Hobby(id = id, name = name, goalMinutes = goalMinutes, milestone = milestone))
            .addOnFailureListener { onError(errorText(R.string.hh_save_failed)) }
    }

    fun updateMilestone(uid: String, hobby: Hobby, milestone: String, onError: (String) -> Unit) {
        userRef(uid).child("hobbies").child(hobby.id).child("milestone").setValue(milestone)
            .addOnFailureListener { onError(errorText(R.string.hh_save_failed)) }
    }

    fun addHobbyMinutes(uid: String, hobbyId: String, minutes: Int, onError: (String) -> Unit) {
        userRef(uid).child("hobbies").child(hobbyId).child("totalMinutes")
            .setValue(ServerValue.increment(minutes.toLong()))
            .addOnFailureListener { onError(errorText(R.string.hh_save_failed)) }
    }

    fun deleteHobby(uid: String, id: String, onError: (String) -> Unit) {
        userRef(uid).child("hobbies").child(id).removeValue()
            .addOnFailureListener { onError(errorText(R.string.hh_delete_failed)) }
    }

    fun saveFocusSession(uid: String, session: FocusSession, onSuccess: () -> Unit, onError: (String) -> Unit) {
        val id = userRef(uid).child("focusSessions").push().key ?: run {
            onError(errorText(R.string.hh_session_save_failed))
            return
        }
        val saved = session.copy(id = id, completedAt = System.currentTimeMillis())
        val updates = mutableMapOf<String, Any>("focusSessions/$id" to saved)
        if (saved.activityType == "hobby" && saved.activityId.isNotBlank()) {
            // Updating both paths together prevents double-counting a saved focus session.
            updates["hobbies/${saved.activityId}/totalMinutes"] = ServerValue.increment(saved.minutes.toLong())
        }
        userRef(uid).updateChildren(updates)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onError(errorText(R.string.hh_session_save_failed)) }
    }
}
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            HabitHackTheme(
                darkTheme = false,
                dynamicColor = false
            ) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground
                ) { innerPadding ->
                    HabitHackerApp(
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }
}

@Composable
fun HabitHackerApp(modifier: Modifier = Modifier) {
    val auth = FirebaseAuth.getInstance()
    val context = LocalContext.current
    val credentialStore = remember(context) { RememberedCredentials(context.applicationContext) }
    var user by remember { mutableStateOf(auth.currentUser) }

    if (user == null) {
        val navController = rememberNavController()
        val fallback = stringResource(R.string.auth_failed)
        val passwordHint = stringResource(R.string.password_too_short)
        val mismatch = stringResource(R.string.hh_passwords_mismatch)
        val credentialError = stringResource(R.string.hh_credentials_error)

        // Login and signup screens
        NavHost(
            navController = navController,
            startDestination = "login",
            modifier = modifier
        ) {
            composable("login") {
                var email by remember { mutableStateOf("") }
                var password by remember { mutableStateOf("") }
                var rememberCredentials by remember { mutableStateOf(false) }
                var loading by remember { mutableStateOf(true) }
                var error by remember { mutableStateOf("") }
                val scope = rememberCoroutineScope()

                // Restore encrypted credentials when the login screen opens.
                LaunchedEffect(Unit) {
                    try {
                        val saved = withContext(Dispatchers.IO) {
                            credentialStore.read()
                        }
                        if (saved != null) {
                            email = saved.first
                            password = saved.second
                            rememberCredentials = true
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = credentialError
                    } finally {
                        loading = false
                    }
                }

                val isButtonEnabled =
                    !loading && email.isNotBlank() && password.isNotBlank()

                LoginScreen(
                    email = email,
                    onEmailChange = { address -> email = address },
                    password = password,
                    onPasswordChange = { pass -> password = pass },
                    rememberCredentials = rememberCredentials,
                    onRememberChange = { checked ->
                        if (checked) {
                            rememberCredentials = true
                        } else {
                            // Opting out removes the saved credentials immediately.
                            loading = true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { credentialStore.clear() }
                                    rememberCredentials = false
                                    error = ""
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    error = credentialError
                                } finally {
                                    loading = false
                                }
                            }
                        }
                    },
                    error = error,
                    isButtonEnabled = isButtonEnabled,
                    onClickButton = {
                        loading = true
                        error = ""
                        val enteredEmail = email.trim()
                        val enteredPassword = password
                        val shouldRemember = rememberCredentials

                        auth.signInWithEmailAndPassword(enteredEmail, enteredPassword)
                            .addOnCompleteListener { task ->
                                if (task.isSuccessful) {
                                    // Save credentials only after Firebase verifies them.
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                if (shouldRemember) {
                                                    credentialStore.save(enteredEmail, enteredPassword)
                                                } else {
                                                    credentialStore.clear()
                                                }
                                            }
                                            user = auth.currentUser
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            auth.signOut()
                                            error = credentialError
                                        } finally {
                                            loading = false
                                        }
                                    }
                                } else {
                                    loading = false
                                    error = task.exception?.localizedMessage ?: fallback
                                }
                            }
                    },
                    onSignUp = { navController.navigate("signup") },
                    loading = loading
                )
            }

            composable("signup") {
                var email by remember { mutableStateOf("") }
                var password by remember { mutableStateOf("") }
                var confirmPassword by remember { mutableStateOf("") }
                var loading by remember { mutableStateOf(false) }
                var error by remember { mutableStateOf("") }

                val isButtonEnabled =
                    !loading && email.isNotBlank() &&
                            password.length >= 6 && password == confirmPassword

                SignUpScreen(
                    email = email,
                    onEmailChange = { address ->
                        email = address
                    },
                    password = password,
                    onPasswordChange = { pass ->
                        password = pass
                    },
                    confirmPassword = confirmPassword,
                    onConfirmPasswordChange = { pass -> confirmPassword = pass },
                    error = error,
                    isButtonEnabled = isButtonEnabled,
                    onClickButton = {
                        if (password.length < 6) {
                            error = passwordHint
                        } else if (password != confirmPassword) {
                            error = mismatch
                        } else {
                            loading = true
                            error = ""

                            auth.createUserWithEmailAndPassword(email.trim(), password)
                                .addOnCompleteListener { task ->
                                    loading = false

                                    if (task.isSuccessful) {
                                        user = auth.currentUser
                                    } else {
                                        error = task.exception?.localizedMessage ?: fallback
                                    }
                                }
                        }
                    },
                    onLogin = {
                        navController.popBackStack()
                    },
                    loading = loading
                )
            }

        }
    } else {
        AppNavigationScreen(
            uid = user!!.uid,
            onLogout = {
                auth.signOut()
                user = null
            },
            modifier = modifier
        )
    }
}

@Composable
fun AppNavigationScreen(
    uid: String,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val navController = rememberNavController()
    val backStackEntry by
    navController.currentBackStackEntryAsState()

    val currentRoute = backStackEntry?.destination?.route
    var habits by remember(uid) { mutableStateOf<List<Habit>>(emptyList()) }
    var hobbies by remember(uid) { mutableStateOf<List<Hobby>>(emptyList()) }
    var sessions by remember(uid) { mutableStateOf<List<FocusSession>>(emptyList()) }
    var habitError by remember(uid) { mutableStateOf("") }
    var hobbyError by remember(uid) { mutableStateOf("") }
    var sessionError by remember(uid) { mutableStateOf("") }
    var habitsLoaded by remember(uid) { mutableStateOf(false) }
    var hobbiesLoaded by remember(uid) { mutableStateOf(false) }
    var sessionsLoaded by remember(uid) { mutableStateOf(false) }
    val databaseLoading = !habitsLoaded || !hobbiesLoaded || !sessionsLoaded
    val readError = stringResource(R.string.hh_database_read_failed)
    val currentReadError by rememberUpdatedState(readError)
    val databaseErrors = listOf(habitError, hobbyError, sessionError)
        .filter { message -> message.isNotBlank() }.distinct()

    // All screens observe the same user-specific Firebase data.
    DisposableEffect(uid) {
        val root = FirebaseHelper.userRef(uid)
        val habitRef = root.child("habits")
        val hobbyRef = root.child("hobbies")
        val sessionRef = root.child("focusSessions")

        val habitListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                try {
                    val results = mutableListOf<Habit>()

                    for (child in snapshot.children) {
                        val item = child.getValue(Habit::class.java)
                        if (item != null) {
                            results.add(item.copy(id = child.key ?: ""))
                        }
                    }

                    habits = results
                    habitError = ""
                } catch (e: Exception) {
                    habitError = currentReadError
                } finally {
                    habitsLoaded = true
                }
            }

            override fun onCancelled(error: DatabaseError) {
                habitError = error.message
                habitsLoaded = true
            }
        }
        val hobbyListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                try {
                    val results = mutableListOf<Hobby>()

                    for (child in snapshot.children) {
                        val item = child.getValue(Hobby::class.java)
                        if (item != null) {
                            results.add(item.copy(id = child.key ?: ""))
                        }
                    }

                    hobbies = results
                    hobbyError = ""
                } catch (e: Exception) {
                    hobbyError = currentReadError
                } finally {
                    hobbiesLoaded = true
                }
            }

            override fun onCancelled(error: DatabaseError) {
                hobbyError = error.message
                hobbiesLoaded = true
            }
        }
        val sessionListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                try {
                    val results = mutableListOf<FocusSession>()

                    for (child in snapshot.children) {
                        val item = child.getValue(FocusSession::class.java)
                        if (item != null) {
                            results.add(item.copy(id = child.key ?: ""))
                        }
                    }

                    sessions = results.sortedByDescending { session -> session.completedAt }
                    sessionError = ""
                } catch (e: Exception) {
                    sessionError = currentReadError
                } finally {
                    sessionsLoaded = true
                }
            }

            override fun onCancelled(error: DatabaseError) {
                sessionError = error.message
                sessionsLoaded = true
            }
        }
        habitRef.addValueEventListener(habitListener)
        hobbyRef.addValueEventListener(hobbyListener)
        sessionRef.addValueEventListener(sessionListener)

        onDispose {
            habitRef.removeEventListener(habitListener)
            hobbyRef.removeEventListener(hobbyListener)
            sessionRef.removeEventListener(sessionListener)
        }
    }

    val tabs = listOf(
        "home" to stringResource(R.string.home),
        "focus" to stringResource(R.string.focus),
        "habits" to stringResource(R.string.habits),
        "hobbies" to stringResource(R.string.hobbies),
        "resources" to stringResource(R.string.resources),
        "statistics" to stringResource(R.string.statistics)
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppBackground)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(LightLavender)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                color = DarkLavender
            )
            TextButton(onClick = onLogout) {
                Text(stringResource(R.string.logout), color = DarkLavender)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tabs.forEach { (route, title) ->
                val tabColor = when (route) {
                    "home" -> LightLavender
                    "focus" -> SkyBlue
                    "habits" -> MintGreen
                    "hobbies" -> Peach
                    "resources" -> SoftPink
                    "statistics" -> PastelYellow
                    else -> LightLavender
                }
                val selected = currentRoute == route

                Button(
                    enabled = !databaseLoading,
                    onClick = {
                        navController.navigate(route) {
                            launchSingleTop = true
                            popUpTo("home") { saveState = true }
                            restoreState = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (selected) DarkLavender else tabColor,
                        contentColor = if (selected) Color.White else DarkText
                    ),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(title)
                }
            }
        }
        for (databaseError in databaseErrors) {
            Text(
                text = stringResource(R.string.firebase_error, databaseError),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        HorizontalDivider()
        Box(modifier = Modifier.weight(1f)) {
            if (databaseLoading) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(color = DarkLavender)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(stringResource(R.string.hh_loading_data))
                }
            } else {
                NavHost(navController = navController, startDestination = "home") {
                    composable("home") {
                        HomeScreen(habits, hobbies, sessions)
                    }

                    composable("focus") {
                        FocusTimerScreen(uid, habits, hobbies)
                    }

                    composable("habits") {
                        HabitTrackerScreen(uid, habits)
                    }

                    composable("hobbies") {
                        HobbyManagerScreen(uid, hobbies)
                    }

                    composable("resources") {
                        ResourceDiscoveryScreen(hobbies)
                    }

                    composable("statistics") {
                        StatisticsScreen(habits, hobbies, sessions)
                    }
                }
            }
        }
    }
}


@Composable
fun LoginScreen(
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    rememberCredentials: Boolean,
    onRememberChange: (Boolean) -> Unit,
    error: String,
    isButtonEnabled: Boolean,
    onClickButton: () -> Unit,
    onSignUp: () -> Unit,
    loading: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFD2C2F3),
                        Color(0xFFFAE3ED),
                        Color(0xFFFFE6C9)
                    )
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.displayMedium,
            color = DarkLavender
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            stringResource(R.string.welcome),
            style = MaterialTheme.typography.headlineMedium,
            color = DarkLavender
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Email block
        OutlinedTextField(
            value = email,
            onValueChange = { address ->
                onEmailChange(address)
            },
            label = { Text(stringResource(R.string.email)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !loading,
            singleLine = true,
            colors = habitFieldColors(DarkLavender)
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Password block
        OutlinedTextField(
            value = password,
            onValueChange = { pass ->
                onPasswordChange(pass)
            },
            label = { Text(stringResource(R.string.password)) },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            enabled = !loading,
            singleLine = true,
            colors = habitFieldColors(DarkLavender)
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Remember credentials on this device only.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.hh_remember_credentials),
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = rememberCredentials,
                onCheckedChange = onRememberChange,
                enabled = !loading
            )
        }

        if (error.isNotBlank()) {
            Text(error, color = MaterialTheme.colorScheme.error)
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(32.dp),
                color = DarkLavender
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

        // Login button
        Button(
            onClick = {
                onClickButton()
            },
            enabled = isButtonEnabled,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = DarkLavender,
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(stringResource(R.string.login))
        }

        TextButton(
            onClick = {
                onSignUp()
            },
            enabled = !loading
        ) {
            Text(stringResource(R.string.need_account))
        }
    }
}

@Composable
fun SignUpScreen(
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    confirmPassword: String,
    onConfirmPasswordChange: (String) -> Unit,
    error: String,
    isButtonEnabled: Boolean,
    onClickButton: () -> Unit,
    onLogin: () -> Unit,
    loading: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFD2C2F3),
                        Color(0xFFFAE3ED),
                        Color(0xFFFFE6C9)
                    )
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.displayMedium,
            color = DarkLavender
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            stringResource(R.string.create_account),
            style = MaterialTheme.typography.headlineMedium,
            color = DarkLavender
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Email block
        OutlinedTextField(
            value = email,
            onValueChange = { address ->
                onEmailChange(address)
            },
            label = { Text(stringResource(R.string.email)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !loading,
            singleLine = true,
            colors = habitFieldColors(DarkLavender)
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Password block
        OutlinedTextField(
            value = password,
            onValueChange = { pass ->
                onPasswordChange(pass)
            },
            label = { Text(stringResource(R.string.password)) },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            enabled = !loading,
            singleLine = true,
            colors = habitFieldColors(DarkLavender)
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Confirm password must match before Firebase signup is allowed.
        OutlinedTextField(
            value = confirmPassword,
            onValueChange = { pass -> onConfirmPasswordChange(pass) },
            label = { Text(stringResource(R.string.hh_confirm_password)) },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            enabled = !loading,
            singleLine = true,
            isError = confirmPassword.isNotEmpty() && password != confirmPassword,
            colors = habitFieldColors(DarkLavender)
        )

        if (confirmPassword.isNotEmpty() && password != confirmPassword) {
            Text(
                stringResource(R.string.hh_passwords_mismatch),
                color = MaterialTheme.colorScheme.error
            )
        }

        Text(
            stringResource(R.string.password_help),
            style = MaterialTheme.typography.bodySmall
        )

        if (password.isNotEmpty() && password.length < 6) {
            Text(
                stringResource(R.string.password_too_short),
                color = MaterialTheme.colorScheme.error
            )
        }

        if (error.isNotBlank()) {
            Text(error, color = MaterialTheme.colorScheme.error)
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(32.dp),
                color = DarkLavender
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

        // Signup button
        Button(
            onClick = {
                onClickButton()
            },
            enabled = isButtonEnabled,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = DarkLavender,
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(stringResource(R.string.signup))
        }

        TextButton(
            onClick = {
                onLogin()
            },
            enabled = !loading
        ) {
            Text(stringResource(R.string.have_account))
        }
    }
}

@Composable
fun HomeScreen(habits: List<Habit>, hobbies: List<Hobby>, sessions: List<FocusSession>) {
    val startToday = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val todaySessions = sessions.filter { it.completedAt >= startToday }
    val todayMinutes = todaySessions.sumOf { it.minutes }
    val completedHabits = habits.count { currentCompletions(it) >= it.goal }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(stringResource(R.string.dashboard), style = MaterialTheme.typography.headlineLarge, color = DarkLavender)
        Spacer(Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = LightLavender,
                contentColor = DarkLavender
            ),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(stringResource(R.string.hh_today_progress), style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("$completedHabits / ${habits.size}", style = MaterialTheme.typography.headlineMedium)
                        Text(stringResource(R.string.hh_habits_completed))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.hh_minutes_display, todayMinutes), style = MaterialTheme.typography.headlineMedium)
                        Text(stringResource(R.string.hh_focus_time))
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        Text(stringResource(R.string.your_habits), style = MaterialTheme.typography.titleLarge, color = DarkGreen)
        if (habits.isEmpty()) Text(stringResource(R.string.no_habits))
        habits.forEach { habit ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (currentCompletions(habit) >= habit.goal) MintGreen else LightGreen,
                    contentColor = DarkGreen
                ),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(habit.name, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.progress_count, currentCompletions(habit), habit.goal))
                    LinearProgressIndicator(
                        progress = { (currentCompletions(habit).toFloat() / habit.goal.coerceAtLeast(1)).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = DarkGreen,
                        trackColor = MintGreen
                    )
                    Text(stringResource(R.string.streak_count, habitStreak(habit)))
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.your_hobbies), style = MaterialTheme.typography.titleLarge, color = DarkPeach)
        if (hobbies.isEmpty()) Text(stringResource(R.string.no_hobbies))
        hobbies.forEach { hobby ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                colors = CardDefaults.cardColors(
                    containerColor = LightPeach,
                    contentColor = DarkPeach
                ),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(hobby.name, style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.minutes_progress, hobby.totalMinutes, hobby.goalMinutes))
                    LinearProgressIndicator(
                        progress = { (hobby.totalMinutes.toFloat() / hobby.goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = DarkPeach,
                        trackColor = Peach
                    )
                    if (hobby.milestone.isNotBlank()) Text(stringResource(R.string.milestone_display, hobby.milestone))
                }
            }
        }
    }
}

@Composable
fun FocusTimerScreen(uid: String, habits: List<Habit>, hobbies: List<Hobby>) {
    var minutesText by remember { mutableStateOf("25") }
    var remainingSeconds by remember { mutableIntStateOf(25 * 60) }
    var isRunning by remember { mutableStateOf(false) }
    var hasStarted by remember { mutableStateOf(false) }
    var flipEnabled by remember { mutableStateOf(false) }
    var selectedActivity by remember { mutableStateOf("general") }
    var menuExpanded by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val savedMessage = stringResource(R.string.session_saved)
    val chooseMinutes = stringResource(R.string.invalid_minutes)
    val context = LocalContext.current
    val hasAccelerometer = remember(context) {
        (context.getSystemService(Context.SENSOR_SERVICE) as SensorManager)
            .getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
    }

    // Only count down when the timer is running. No ViewModel is needed here.
    LaunchedEffect(isRunning) {
        if (isRunning) {
            // Monotonic clock avoids slowing down when app is briefly backgrounded.
            var lastTick = SystemClock.elapsedRealtime()
            while (isRunning && remainingSeconds > 0) {
                delay(200)
                val now = SystemClock.elapsedRealtime()
                val elapsedWholeSeconds = ((now - lastTick) / 1000).toInt()
                if (elapsedWholeSeconds > 0) {
                    lastTick += elapsedWholeSeconds * 1000L
                    remainingSeconds = (remainingSeconds - elapsedWholeSeconds).coerceAtLeast(0)
                }
            }
            if (remainingSeconds == 0 && hasStarted) {
                isRunning = false
                hasStarted = false
                val activityType = when {
                    selectedActivity.startsWith("habit:") -> "habit"
                    selectedActivity.startsWith("hobby:") -> "hobby"
                    else -> "general"
                }
                val activityId = selectedActivity.substringAfter(':', "")
                val activityName = when (activityType) {
                    "habit" -> habits.firstOrNull { it.id == activityId }?.name.orEmpty()
                    "hobby" -> hobbies.firstOrNull { it.id == activityId }?.name.orEmpty()
                    else -> ""
                }
                val sessionMinutes = minutesText.toIntOrNull() ?: 25
                FirebaseHelper.saveFocusSession(
                    uid, FocusSession(
                        activityType = activityType,
                        activityId = activityId,
                        activityName = activityName,
                        minutes = sessionMinutes
                    ),
                    onSuccess = { message = savedMessage },
                    onError = { message = it }
                )
            }
        }
    }

    // One face-down gesture starts one session. Flip it back before starting another.
    val currentFlipAction by rememberUpdatedState(newValue = {
        if (!isRunning && !hasStarted && remainingSeconds > 0 && minutesText.toIntOrNull() in 1..240) {
            remainingSeconds = (minutesText.toIntOrNull() ?: 25) * 60
            isRunning = true
            hasStarted = true
        }
    })
    DisposableEffect(context, flipEnabled) {
        if (!flipEnabled) {
            onDispose { }
        } else {
            val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            var faceDownAt = 0L
            var triggered = false
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val z = event.values[2]
                    val now = SystemClock.elapsedRealtime()
                    if (z < -7f) {
                        if (faceDownAt == 0L) faceDownAt = now
                        if (!triggered && now - faceDownAt > 1200L) {
                            triggered = true
                            currentFlipAction()
                        }
                    } else if (z > -3f) {
                        faceDownAt = 0L
                        triggered = false
                    }
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
            }
            if (sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            onDispose { manager.unregisterListener(listener) }
        }
    }

    val selectedName = when {
        selectedActivity == "general" -> stringResource(R.string.general_focus)
        selectedActivity.startsWith("habit:") -> habits.firstOrNull {
            it.id == selectedActivity.substringAfter(':')
        }?.name ?: stringResource(R.string.general_focus)
        else -> hobbies.firstOrNull {
            it.id == selectedActivity.substringAfter(':')
        }?.name ?: stringResource(R.string.general_focus)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FocusBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(stringResource(R.string.focus_timer), style = MaterialTheme.typography.headlineLarge, color = DarkBlue)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = minutesText,
            onValueChange = { newText ->
                minutesText = newText
                if (!hasStarted) {
                    val minutes = newText.toIntOrNull()
                    if (minutes != null && minutes in 1..240) remainingSeconds = minutes * 60
                }
            },
            enabled = !hasStarted,
            label = { Text(stringResource(R.string.timer_minutes)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            colors = habitFieldColors(DarkBlue)
        )
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.link_activity))
        Box {
            OutlinedButton(
                onClick = { menuExpanded = true },
                enabled = !hasStarted,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = DarkBlue)
            ) {
                Text(selectedName)
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.general_focus)) },
                    onClick = { selectedActivity = "general"; menuExpanded = false }
                )
                habits.forEach { habit ->
                    DropdownMenuItem(text = { Text(habit.name) }, onClick = {
                        selectedActivity = "habit:${habit.id}"
                        menuExpanded = false
                    })
                }
                hobbies.forEach { hobby ->
                    DropdownMenuItem(text = { Text(hobby.name) }, onClick = {
                        selectedActivity = "hobby:${hobby.id}"
                        menuExpanded = false
                    })
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        val totalSeconds = (minutesText.toIntOrNull() ?: 25).coerceIn(1, 240) * 60
        val progress = (remainingSeconds.toFloat() / totalSeconds).coerceIn(0f, 1f)

        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                progress = { progress },
                modifier = Modifier.size(240.dp),
                color = DarkBlue,
                trackColor = SkyBlue,
                strokeWidth = 14.dp
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "%02d:%02d".format(remainingSeconds / 60, remainingSeconds % 60),
                    style = MaterialTheme.typography.displaySmall,
                    color = DarkBlue
                )
                Text(stringResource(R.string.hh_time_remaining), color = DarkBlue)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row {
            Button(onClick = {
                val minutes = minutesText.toIntOrNull()
                if (minutes == null || minutes !in 1..240) {
                    message = chooseMinutes
                } else {
                    if (!hasStarted && remainingSeconds == 0) remainingSeconds = minutes * 60
                    if (!hasStarted && remainingSeconds != minutes * 60) remainingSeconds = minutes * 60
                    hasStarted = true
                    isRunning = !isRunning
                    message = ""
                }
            },
                colors = ButtonDefaults.buttonColors(
                    containerColor = DarkBlue,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (isRunning) stringResource(R.string.pause) else if (hasStarted) stringResource(R.string.resume) else stringResource(R.string.start))
            }
            Spacer(Modifier.width(10.dp))
            OutlinedButton(onClick = {
                isRunning = false
                hasStarted = false
                remainingSeconds = (minutesText.toIntOrNull() ?: 25).coerceIn(1, 240) * 60
                message = ""
            }, colors = ButtonDefaults.outlinedButtonColors(contentColor = DarkBlue)) {
                Text(stringResource(R.string.reset))
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(stringResource(R.string.flip_to_focus), modifier = Modifier.weight(1f))
            Switch(
                checked = flipEnabled,
                onCheckedChange = { flipEnabled = it },
                enabled = hasAccelerometer,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = DarkBlue,
                    uncheckedTrackColor = SkyBlue
                )
            )
        }
        Text(
            if (hasAccelerometer) stringResource(R.string.flip_explanation)
            else stringResource(R.string.sensor_unavailable),
            style = MaterialTheme.typography.bodySmall
        )
        if (message.isNotBlank()) Text(message, color = DarkBlue)
    }
}
@Composable
fun HabitTrackerScreen(uid: String, habits: List<Habit>) {
    var name by remember { mutableStateOf("") }
    var frequency by remember { mutableStateOf("daily") }
    var goalText by remember { mutableStateOf("1") }
    var error by remember { mutableStateOf("") }
    val invalidGoal = stringResource(R.string.invalid_goal)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(HabitBackground)
            .padding(16.dp)
    ) {
        // Add a new item
        item {
            Column {
                Text(stringResource(R.string.habit_tracker), style = MaterialTheme.typography.headlineLarge, color = DarkGreen)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { text ->
                        name = text
                    },
                    label = { Text(stringResource(R.string.habit_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = habitFieldColors(DarkGreen)
                )
                Row {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        RadioButton(
                            selected = frequency == "daily",
                            onClick = { frequency = "daily" },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = DarkGreen,
                                unselectedColor = DarkGreen.copy(alpha = 0.6f)
                            )
                        )
                        Text(stringResource(R.string.daily))
                    }
                    Spacer(Modifier.width(20.dp))
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        RadioButton(
                            selected = frequency == "weekly",
                            onClick = { frequency = "weekly" },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = DarkGreen,
                                unselectedColor = DarkGreen.copy(alpha = 0.6f)
                            )
                        )
                        Text(stringResource(R.string.weekly))
                    }
                }
                OutlinedTextField(
                    value = goalText,
                    onValueChange = { text ->
                        goalText = text
                    },
                    label = { Text(stringResource(R.string.completion_goal)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = habitFieldColors(DarkGreen)
                )
                Button(onClick = {
                    val goal = goalText.toIntOrNull()
                    if (name.isBlank() || goal == null || goal < 1) {
                        error = invalidGoal
                    } else {
                        FirebaseHelper.addHabit(uid, name.trim(), frequency, goal) { error = it }
                        name = ""
                        goalText = "1"
                        error = ""
                    }
                },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DarkGreen,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) { Text(stringResource(R.string.add_habit)) }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)

                Spacer(modifier = Modifier.height(12.dp))
            }
        }

        if (habits.isEmpty()) {
            item {
                Text(stringResource(R.string.no_habits))
            }
        }

        // Display saved habits
        items(habits, key = { habit -> habit.id }) { habit ->
            HabitItem(
                uid = uid,
                habit = habit,
                onError = { message ->
                    error = message
                }
            )
        }
    }
}

@Composable
fun HabitItem(
    uid: String,
    habit: Habit,
    onError: (String) -> Unit
) {
    val completed = currentCompletions(habit)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (completed >= habit.goal) MintGreen else LightGreen,
            contentColor = DarkGreen
        ),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(habit.name, style = MaterialTheme.typography.titleLarge)
            Text(if (habit.frequency == "weekly") stringResource(R.string.weekly) else stringResource(R.string.daily))
            Text(stringResource(R.string.progress_count, completed, habit.goal))
            LinearProgressIndicator(
                progress = { (completed.toFloat() / habit.goal.coerceAtLeast(1)).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = DarkGreen,
                trackColor = Color.White.copy(alpha = 0.75f)
            )
            Text(stringResource(R.string.streak_count, habitStreak(habit)))
            Row {
                Button(enabled = completed < habit.goal, onClick = {
                    FirebaseHelper.completeHabit(uid, habit, onError)
                }, colors = ButtonDefaults.buttonColors(
                    containerColor = DarkGreen,
                    contentColor = Color.White
                )) {
                    if (completed >= habit.goal) {
                        Text(stringResource(R.string.hh_completed))
                    } else {
                        Text(stringResource(R.string.mark_complete))
                    }
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = {
                    FirebaseHelper.deleteHabit(uid, habit.id, onError)
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
fun HobbyManagerScreen(uid: String, hobbies: List<Hobby>) {
    var hobbyName by remember { mutableStateOf("") }
    var goalHours by remember { mutableStateOf("10") }
    var milestone by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val invalidGoal = stringResource(R.string.invalid_goal)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(HobbyBackground)
            .padding(16.dp)
    ) {
        // Add a new item
        item {
            Column {
                Text(stringResource(R.string.hobby_manager), style = MaterialTheme.typography.headlineLarge, color = DarkPeach)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = hobbyName,
                    onValueChange = { text ->
                        hobbyName = text
                    },
                    label = { Text(stringResource(R.string.hobby_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = habitFieldColors(DarkPeach)
                )
                OutlinedTextField(
                    value = goalHours,
                    onValueChange = { text ->
                        goalHours = text
                    },
                    label = { Text(stringResource(R.string.goal_hours)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    colors = habitFieldColors(DarkPeach)
                )
                OutlinedTextField(
                    value = milestone,
                    onValueChange = { text ->
                        milestone = text
                    },
                    label = { Text(stringResource(R.string.milestone)) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = habitFieldColors(DarkPeach)
                )
                Button(onClick = {
                    val hours = goalHours.toIntOrNull()
                    if (hobbyName.isBlank() || hours == null || hours < 1 || hours > 1000000) {
                        error = invalidGoal
                    } else {
                        FirebaseHelper.addHobby(uid, hobbyName.trim(), hours * 60, milestone.trim()) { error = it }
                        hobbyName = ""
                        goalHours = "10"
                        milestone = ""
                        error = ""
                    }
                },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DarkPeach,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) { Text(stringResource(R.string.add_hobby)) }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)

                Spacer(modifier = Modifier.height(12.dp))
            }
        }

        if (hobbies.isEmpty()) {
            item {
                Text(stringResource(R.string.no_hobbies))
            }
        }

        // Display saved hobbies
        items(hobbies, key = { hobby -> hobby.id }) { hobby ->
            HobbyCard(uid, hobby, onError = { error = it })
        }
    }
}

@Composable
fun HobbyCard(uid: String, hobby: Hobby, onError: (String) -> Unit) {
    var updatedMilestone by rememberSaveable(hobby.id, hobby.milestone) { mutableStateOf(hobby.milestone) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = LightPeach,
            contentColor = DarkPeach
        ),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(hobby.name, style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.minutes_progress, hobby.totalMinutes, hobby.goalMinutes))
            LinearProgressIndicator(
                progress = { (hobby.totalMinutes.toFloat() / hobby.goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = DarkPeach,
                trackColor = Peach
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = updatedMilestone,
                onValueChange = { text ->
                    updatedMilestone = text
                },
                label = { Text(stringResource(R.string.milestone)) },
                modifier = Modifier.fillMaxWidth(),
                colors = habitFieldColors(DarkPeach)
            )
            Row {
                TextButton(onClick = {
                    FirebaseHelper.updateMilestone(uid, hobby, updatedMilestone.trim(), onError)
                }) { Text(stringResource(R.string.save_milestone), color = DarkPeach) }
                TextButton(onClick = { FirebaseHelper.addHobbyMinutes(uid, hobby.id, 15, onError) }) {
                    Text(stringResource(R.string.add_15_minutes), color = DarkPeach)
                }
            }
            TextButton(onClick = { FirebaseHelper.deleteHobby(uid, hobby.id, onError) }) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

class OpenLibraryManager {
    val okHttpClient: OkHttpClient

    init {
        val builder = OkHttpClient.Builder()
        okHttpClient = builder.build()
    }

    suspend fun searchBooks(
        searchTerm: String
    ): List<Book> = withContext(Dispatchers.IO) {

        val encodedSearch = URLEncoder.encode(searchTerm, "UTF-8")

        val request = Request.Builder()
            .url(
                "https://openlibrary.org/search.json?q=$encodedSearch" +
                        "&fields=key,title,author_name,cover_i,first_publish_year" +
                        "&limit=15"
            )
            .get()
            .build()

        okHttpClient.newCall(request).execute().use { response ->

            val responseBody = response.body?.string()

            if (!response.isSuccessful || responseBody.isNullOrEmpty()) {
                throw Exception(
                    "Open Library HTTP ${response.code}: ${response.message}"
                )
            }

            val books = mutableListOf<Book>()
            val json = JSONObject(responseBody)
            val results = json.optJSONArray("docs")

            if (results != null) {
                for (i in 0 until results.length()) {
                    val book = results.optJSONObject(i) ?: continue
                    val authorsArray = book.optJSONArray("author_name")
                    val authors = mutableListOf<String>()

                    if (authorsArray != null) {
                        for (j in 0 until authorsArray.length()) {
                            val author = authorsArray.optString(j)

                            if (author.isNotBlank()) {
                                authors.add(author)
                            }
                        }
                    }

                    val year = book.optInt("first_publish_year", 0)
                    var publishYear = ""

                    if (year > 0) {
                        publishYear = year.toString()
                    }

                    books.add(
                        Book(
                            key = book.optString("key"),
                            title = book.optString("title"),
                            authors = authors.joinToString(", "),
                            year = publishYear,
                            coverId = book.optInt("cover_i", 0)
                        )
                    )
                }
            }

            books
        }
    }
}

@Composable
fun ResourceDiscoveryScreen(hobbies: List<Hobby>) {
    val manager = remember { OpenLibraryManager() }
    val requestFailed = stringResource(R.string.hh_book_search_failed)

    var term by remember { mutableStateOf("") }
    var searchTerm by remember { mutableStateOf("") }
    var searchNumber by remember { mutableIntStateOf(0) }

    var books by remember {
        mutableStateOf<List<Book>>(emptyList())
    }

    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    // Load books when the user submits a search
    LaunchedEffect(searchTerm, searchNumber) {
        if (searchTerm.isNotBlank()) {
            loading = true
            error = ""
            books = emptyList()

            try {
                books = manager.searchBooks(
                    searchTerm = searchTerm
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = requestFailed
            }

            loading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ResourceBackground)
            .padding(16.dp)
    ) {
        Text(
            stringResource(R.string.resource_discovery),
            style = MaterialTheme.typography.headlineLarge,
            color = DarkPink
        )

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedTextField(
            value = term,
            enabled = !loading,
            onValueChange = { text ->
                term = text
            },
            label = { Text(stringResource(R.string.search_books)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            colors = habitFieldColors(DarkPink)
        )

        Button(
            onClick = {
                loading = true
                searchTerm = term.trim()
                searchNumber++
            },
            enabled = !loading && term.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = DarkPink,
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(stringResource(R.string.search))
        }

        // Search by hobby
        if (hobbies.isNotEmpty()) {
            Text(stringResource(R.string.search_hobbies))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                hobbies.forEach { hobby ->
                    Button(
                        onClick = {
                            term = hobby.name
                            loading = true
                            searchTerm = hobby.name.trim()
                            searchNumber++
                        },
                        enabled = !loading && hobby.name.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SoftPink,
                            contentColor = DarkPink
                        ),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Text(hobby.name)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Book results
        Box(modifier = Modifier.weight(1f)) {
            if (loading) {
                CircularProgressIndicator(color = DarkPink)
            } else if (error.isNotEmpty()) {
                Text(error, color = MaterialTheme.colorScheme.error)
            } else if (books.isEmpty() && searchTerm.isNotBlank()) {
                Text(stringResource(R.string.no_books))
            } else {
                LazyColumn {
                    items(books) { book ->
                        BookItem(book)
                    }
                }
            }
        }
    }
}

@Composable
fun BookItem(book: Book) {
    val context = LocalContext.current
    val unknownAuthor = stringResource(R.string.unknown_author)
    val browserError = stringResource(R.string.hh_browser_error)
    var error by remember(book.key) { mutableStateOf("") }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = BookPink,
            contentColor = DarkPink
        ),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp)
        ) {
            if (book.coverId > 0) {
                AsyncImage(
                    model = "https://covers.openlibrary.org/b/id/${book.coverId}-M.jpg",
                    contentDescription = book.title,
                    modifier = Modifier
                        .width(85.dp)
                        .height(115.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )

                Spacer(modifier = Modifier.width(12.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    book.title,
                    style = MaterialTheme.typography.titleMedium
                )

                if (book.authors.isNotBlank()) {
                    Text(book.authors)
                } else {
                    Text(unknownAuthor)
                }

                if (book.year.isNotBlank()) {
                    Text(book.year)
                }

                if (book.key.startsWith("/works/") || book.key.startsWith("/books/")) {
                    TextButton(
                        onClick = {
                            val intent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://openlibrary.org${book.key}")
                            )
                            try {
                                context.startActivity(intent)
                                error = ""
                            } catch (e: ActivityNotFoundException) {
                                error = browserError
                            } catch (e: SecurityException) {
                                error = browserError
                            }
                        }
                    ) {
                        Text(stringResource(R.string.view_book), color = DarkPink)
                    }
                }
                if (error.isNotBlank()) {
                    Text(error, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
fun StatisticsScreen(habits: List<Habit>, hobbies: List<Hobby>, sessions: List<FocusSession>) {
    val sevenDaysAgo = LocalDate.now().minusDays(6)
        .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val recentSessions = sessions.filter { it.completedAt >= sevenDaysAgo }
    val completedHabits = habits.count { currentCompletions(it) >= it.goal }
    val habitRate = if (habits.isEmpty()) 0 else completedHabits * 100 / habits.size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StatisticsBackground)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(stringResource(R.string.statistics), style = MaterialTheme.typography.headlineLarge, color = DarkYellow)
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatisticsCard(stringResource(R.string.hh_total_sessions_label), sessions.size.toString(), LightLavender, DarkLavender, Modifier.weight(1f))
            StatisticsCard(stringResource(R.string.hh_total_focus_label), sessions.sumOf { it.minutes }.toString(), SkyBlue, DarkBlue, Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatisticsCard(stringResource(R.string.hh_last_seven_days_label), stringResource(R.string.hh_minutes_display, recentSessions.sumOf { it.minutes }), LightPeach, DarkPeach, Modifier.weight(1f))
            StatisticsCard(stringResource(R.string.hh_habit_completion_label), stringResource(R.string.hh_percentage_display, habitRate), MintGreen, DarkGreen, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.hobby_progress), style = MaterialTheme.typography.titleLarge, color = DarkYellow)
        hobbies.forEach { hobby ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                colors = CardDefaults.cardColors(
                    containerColor = LightPeach,
                    contentColor = DarkPeach
                ),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(hobby.name)
                    Text(stringResource(R.string.minutes_progress, hobby.totalMinutes, hobby.goalMinutes))
                    LinearProgressIndicator(
                        progress = { (hobby.totalMinutes.toFloat() / hobby.goalMinutes.coerceAtLeast(1)).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = DarkPeach,
                        trackColor = Peach
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.recent_sessions), style = MaterialTheme.typography.titleLarge, color = DarkYellow)
        if (sessions.isEmpty()) Text(stringResource(R.string.no_sessions))
        sessions.take(20).forEach { session ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = PastelYellow,
                    contentColor = DarkYellow
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        session.activityName.ifBlank { stringResource(R.string.general_focus) },
                        modifier = Modifier.weight(1f)
                    )
                    Text(stringResource(R.string.hh_minutes_display, session.minutes), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
fun StatisticsCard(
    title: String,
    value: String,
    backgroundColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = backgroundColor,
            contentColor = textColor
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(value, style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(6.dp))
            Text(title, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
