package com.example.snakewise

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.util.Log
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.MutableData
import com.google.firebase.database.ServerValue
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.util.Locale

class MainActivity : AppCompatActivity() {

    data class Question(val question: String, val options: List<String>, val answer: Int)

    private lateinit var auth: FirebaseAuth
    private lateinit var database: DatabaseReference
    private lateinit var firestore: FirebaseFirestore
    private lateinit var credentialManager: CredentialManager

    private lateinit var containerGlobalRooms: LinearLayout
    private lateinit var overlayGlobalRooms: View
    private lateinit var overlayWaitingLobby: View
    private lateinit var overlayHostWaitingLobby: View
    private lateinit var overlayEditUsername: View
    private lateinit var overlayHowToPlay: View
    private lateinit var tvCurrentUsername: TextView
    private lateinit var etNewUsername: EditText

    private var lobbyId: String? = null
    private var selectedColor: String? = null
    private var currentUsername: String? = null
    private var userListener: ListenerRegistration? = null
    private var lobbyListener: ValueEventListener? = null
    private var liveRankListener: ValueEventListener? = null
    private var globalRoomsListener: ValueEventListener? = null
    private var foodListener: ValueEventListener? = null
    private var playersPositionListener: ValueEventListener? = null
    private var statusListener: ValueEventListener? = null
    private var countdownRunnable: Runnable? = null

    private val currentlyTakenColors = mutableSetOf<String>()

    private var questionsList = mutableListOf<Question>()

    private var lives = 3
    private var score = 0
    private var secondsRemaining = 300
    private var gameTimerHandler = Handler(Looper.getMainLooper())
    private var gameTimerRunnable: Runnable? = null
    private var isQuizActive = false
    
    private var quizTimerHandler = Handler(Looper.getMainLooper())
    private var quizTimerRunnable: Runnable? = null
    private var quizSecondsLeft = 10

    private val dbUrl = "https://snakewise-75172-default-rtdb.asia-southeast1.firebasedatabase.app/"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        auth = FirebaseAuth.getInstance()
        
        database = FirebaseDatabase.getInstance(dbUrl).reference
        firestore = FirebaseFirestore.getInstance()
        credentialManager = CredentialManager.create(this)

        loadQuestions()
        showSplashScreen()
    }

    private fun loadQuestions() {
        questionsList.clear()
        try {
            val jsonString = assets.open("questions.json").bufferedReader().use { it.readText() }
            val jsonArray = JSONArray(jsonString)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val questionText = obj.getString("question")
                val optionsArray = obj.getJSONArray("options")
                val options = mutableListOf<String>()
                for (j in 0 until optionsArray.length()) {
                    options.add(optionsArray.getString(j))
                }

                val answerString = obj.getString("answer")
                val answerIndex = options.indexOf(answerString)

                if (answerIndex != -1) {
                    questionsList.add(Question(questionText, options, answerIndex))
                }
            }
            questionsList.shuffle()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun showSplashScreen() {
        setContentView(R.layout.splashscreen)
        val splashImage = findViewById<ImageView>(R.id.splashImage)
        Glide.with(this).load(R.drawable.snakewiseloading).into(splashImage)

        Handler(Looper.getMainLooper()).postDelayed({
            if (auth.currentUser != null) {
                initLobby()
            } else {
                showMenuPage()
            }
        }, 3000)
    }

    private fun showMenuPage() {
        setContentView(R.layout.main)
        val bg = findViewById<ImageView>(R.id.ivBackgroundGif)
        Glide.with(this).load(R.drawable.snakewisemain).into(bg)

        findViewById<View>(R.id.mainRoot).setOnClickListener {
            showWelcomePage()
        }
    }

    private fun showWelcomePage() {
        setContentView(R.layout.activity_main)
        findViewById<Button>(R.id.btnMainLogin).setOnClickListener {
            showLoginPage()
        }
        findViewById<Button>(R.id.btnMainRegister).setOnClickListener {
            showRegisterPage()
        }
    }

    private fun showLoginPage() {
        setContentView(R.layout.login)
        val emailField = findViewById<EditText>(R.id.username_login)
        val passwordField = findViewById<EditText>(R.id.password_login)
        val btnLogin = findViewById<Button>(R.id.login2_btn)
        val btnGoToRegister = findViewById<View>(R.id.layout_register_link)
        val ivPasswordToggle = findViewById<ImageView>(R.id.ivShowPassword)
        val btnGoogleLogin = findViewById<View>(R.id.google_login_btn)

        var isPasswordVisible = false
        ivPasswordToggle?.setOnClickListener {
            isPasswordVisible = !isPasswordVisible
            if (isPasswordVisible) {
                passwordField.transformationMethod = HideReturnsTransformationMethod.getInstance()
                ivPasswordToggle.setImageResource(R.drawable.ic_lock_open_outline)
            } else {
                passwordField.transformationMethod = PasswordTransformationMethod.getInstance()
                ivPasswordToggle.setImageResource(R.drawable.ic_lock_outline)
            }
            passwordField.setSelection(passwordField.text.length)
        }

        btnLogin.setOnClickListener {
            val email = emailField.text.toString().trim()
            val password = passwordField.text.toString().trim()
            if (email.isNotEmpty() && password.isNotEmpty()) {
                auth.signInWithEmailAndPassword(email, password)
                    .addOnCompleteListener { task ->
                        if (task.isSuccessful) {
                            initLobby()
                        } else {
                            Toast.makeText(this, String.format(Locale.getDefault(), "Login Failed: %s", task.exception?.message), Toast.LENGTH_SHORT).show()
                        }
                    }
            } else {
                Toast.makeText(this, "Please fill in all fields", Toast.LENGTH_SHORT).show()
            }
        }

        btnGoToRegister?.setOnClickListener {
            showRegisterPage()
        }

        btnGoogleLogin?.setOnClickListener {
            signInWithGoogle()
        }
    }

    private fun showRegisterPage() {
        setContentView(R.layout.register)
        val emailField = findViewById<EditText>(R.id.email_signup)
        val usernameField = findViewById<EditText>(R.id.et_username_signup)
        val passwordField = findViewById<EditText>(R.id.password_signup)
        val btnRegister = findViewById<Button>(R.id.signup2_btn)
        val btnGoToLogin = findViewById<View>(R.id.layout_login_link)
        val ivPasswordToggle = findViewById<ImageView>(R.id.ivShowPasswordSignup)
        val btnGoogleSignup = findViewById<View>(R.id.google_signup_btn)

        var isPasswordVisible = false
        ivPasswordToggle?.setOnClickListener {
            isPasswordVisible = !isPasswordVisible
            if (isPasswordVisible) {
                passwordField.transformationMethod = HideReturnsTransformationMethod.getInstance()
                ivPasswordToggle.setImageResource(R.drawable.ic_lock_open_outline)
            } else {
                passwordField.transformationMethod = PasswordTransformationMethod.getInstance()
                ivPasswordToggle.setImageResource(R.drawable.ic_lock_outline)
            }
            passwordField.setSelection(passwordField.text.length)
        }

        btnRegister.setOnClickListener {
            val email = emailField.text.toString().trim()
            val username = usernameField.text.toString().trim()
            val password = passwordField.text.toString().trim()

            if (email.isNotEmpty() && username.isNotEmpty() && password.isNotEmpty()) {
                auth.createUserWithEmailAndPassword(email, password)
                    .addOnCompleteListener { task ->
                        if (task.isSuccessful) {
                            val userId = auth.currentUser?.uid ?: return@addOnCompleteListener
                            val userMap = mapOf("username" to username, "email" to email)
                            firestore.collection("users").document(userId).set(userMap)
                                .addOnSuccessListener {
                                    currentUsername = username
                                    initLobby()
                                }
                                .addOnFailureListener {
                                    Toast.makeText(this, "Failed to save user data", Toast.LENGTH_SHORT).show()
                                }
                        } else {
                            Toast.makeText(this, String.format(Locale.getDefault(), "Registration Failed: %s", task.exception?.message), Toast.LENGTH_SHORT).show()
                        }
                    }
            } else {
                Toast.makeText(this, "Please fill in all fields", Toast.LENGTH_SHORT).show()
            }
        }

        btnGoToLogin?.setOnClickListener {
            showLoginPage()
        }

        btnGoogleSignup?.setOnClickListener {
            signInWithGoogle()
        }
    }

    private fun signInWithGoogle() {
        val googleIdOption = GetGoogleIdOption.Builder()
            .setServerClientId(getString(R.string.default_web_client_id))
            .setFilterByAuthorizedAccounts(false)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        lifecycleScope.launch {
            try {
                val result = credentialManager.getCredential(this@MainActivity, request)
                handleGoogleSignIn(result.credential)
            } catch (e: Exception) {
                Log.e("GoogleAuth", String.format(Locale.getDefault(), "Error: %s", e.message))
                Toast.makeText(this@MainActivity, "Google Sign-In failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun handleGoogleSignIn(credential: Credential) {
        if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCredential = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)

            auth.signInWithCredential(firebaseCredential)
                .addOnCompleteListener(this) { task ->
                    if (task.isSuccessful) {
                        val user = auth.currentUser
                        val userId = user?.uid ?: return@addOnCompleteListener

                        firestore.collection("users").document(userId).get()
                            .addOnSuccessListener { document ->
                                if (document.exists()) {
                                    currentUsername = document.getString("username")
                                    initLobby()
                                } else {
                                    val googleName = user.displayName ?: "User_${userId.take(4)}"
                                    val userMap = mapOf(
                                        "uid" to userId,
                                        "username" to googleName,
                                        "email" to (user.email ?: ""),
                                        "totalScore" to 0L,
                                        "createdAt" to System.currentTimeMillis()
                                    )

                                    firestore.collection("users").document(userId).set(userMap)
                                        .addOnSuccessListener {
                                            currentUsername = googleName
                                            initLobby()
                                        }
                                }
                            }
                    } else {
                        Toast.makeText(this, "Firebase Auth failed: ${task.exception?.message}", Toast.LENGTH_SHORT).show()
                    }
                }
        }
    }

    private fun initLobby() {
        setContentView(R.layout.lobby)

        containerGlobalRooms = findViewById(R.id.containerGlobalRooms)
        overlayGlobalRooms = findViewById(R.id.overlayGlobalRooms)
        overlayWaitingLobby = findViewById(R.id.overlayWaitingLobby)
        overlayHostWaitingLobby = findViewById(R.id.overlayHostWaitingLobby)
        overlayEditUsername = findViewById(R.id.overlayEditUsername)
        overlayHowToPlay = findViewById(R.id.overlayHowToPlay)
        tvCurrentUsername = findViewById(R.id.tvCurrentUsername)
        etNewUsername = findViewById(R.id.etNewUsername)

        currentUsername?.let { tvCurrentUsername.text = it }

        setupUsernameLogic()
        setupLobbyButtons()
    }

    private fun setupUsernameLogic() {
        startListeningForUsername()

        findViewById<TextView>(R.id.btnEditUsername).setOnClickListener {
            overlayEditUsername.visibility = View.VISIBLE
            etNewUsername.setText(currentUsername ?: tvCurrentUsername.text)
            etNewUsername.requestFocus()
            etNewUsername.setSelection(etNewUsername.text.length)

            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(etNewUsername, InputMethodManager.SHOW_IMPLICIT)
        }

        findViewById<Button>(R.id.btnSaveUsername).setOnClickListener {
            val newName = etNewUsername.text.toString().trim()
            if (newName.isNotEmpty() && newName != currentUsername) {
                updateUsername(newName)
            }
            overlayEditUsername.visibility = View.GONE
            hideKeyboard()
        }

        findViewById<Button>(R.id.btnCancelEdit).setOnClickListener {
            overlayEditUsername.visibility = View.GONE
            hideKeyboard()
        }
    }

    private fun startListeningForUsername() {
        val userId = auth.currentUser?.uid ?: return
        userListener?.remove()
        userListener = firestore.collection("users").document(userId)
            .addSnapshotListener { snapshot, e ->
                if (e != null) return@addSnapshotListener
                if (snapshot != null && snapshot.exists()) {
                    val username = snapshot.getString("username")
                    if (username != null) {
                        currentUsername = username
                        tvCurrentUsername.text = username
                        updateUsernameInLobby(username)
                    }
                }
            }
    }

    private fun setupLobbyButtons() {
        findViewById<View>(R.id.btnCreateRoom).setOnClickListener {
            createRoom()
        }

        findViewById<View>(R.id.btnJoinByCode).setOnClickListener {
            val code = findViewById<EditText>(R.id.etRoomCode).text.toString().trim()
            if (code.length == 4) {
                attemptJoinPrivateRoom(code)
            } else {
                Toast.makeText(this, "Please enter a 4-digit code", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<View>(R.id.tvHowToPlay).setOnClickListener {
            overlayHowToPlay.visibility = View.VISIBLE
        }

        findViewById<Button>(R.id.btnBackFromHowTo).setOnClickListener {
            overlayHowToPlay.visibility = View.GONE
        }

        findViewById<Button>(R.id.btnLogout).setOnClickListener {
            auth.signOut()
            showWelcomePage()
        }

        findViewById<Button>(R.id.btnJoinGlobal).setOnClickListener {
            overlayGlobalRooms.visibility = View.VISIBLE
            listenToGlobalRooms()
        }

        findViewById<Button>(R.id.btnCancelGlobal).setOnClickListener {
            overlayGlobalRooms.visibility = View.GONE
            stopListeningToGlobalRooms()
        }

        findViewById<Button>(R.id.btnRefreshGlobal).setOnClickListener {
            stopListeningToGlobalRooms()
            listenToGlobalRooms()
        }
    }

    private fun createRoom() {
        val roomCode = (1000..9999).random().toString()
        val userId = auth.currentUser?.uid ?: return
        
        val roomData = mapOf(
            "hostId" to userId,
            "status" to "waiting",
            "isPrivate" to true,
            "createdAt" to ServerValue.TIMESTAMP
        )

        database.child("lobbies").child(roomCode).setValue(roomData)
            .addOnSuccessListener {
                loadLobbyUI(roomCode, isHost = true)
            }
            .addOnFailureListener { e ->
                Toast.makeText(this, "Create Room Failed: ${e.message}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun attemptJoinPrivateRoom(enteredCode: String) {
        database.child("lobbies").child(enteredCode).get().addOnSuccessListener { snapshot ->
            if (snapshot.exists()) {
                val isPrivate = snapshot.child("isPrivate").getValue(Boolean::class.java) ?: false
                val currentPlayers = snapshot.child("players").childrenCount
                
                if (isPrivate && currentPlayers < 4) {
                    loadLobbyUI(enteredCode, isHost = false)
                } else if (currentPlayers >= 4) {
                    Toast.makeText(this, "Room is full!", Toast.LENGTH_SHORT).show()
                } else if (!isPrivate) {
                    Toast.makeText(this, "This is not a private room.", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(this, "Room does not exist. Please check the 4-digit code.", Toast.LENGTH_SHORT).show()
            }
        }.addOnFailureListener {
            Toast.makeText(this, "Error accessing database.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun listenToGlobalRooms() {
        if (globalRoomsListener != null) return

        globalRoomsListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                containerGlobalRooms.removeAllViews()

                val defaultCode = "1234"
                val defaultCount = snapshot.child(defaultCode).child("players").childrenCount
                addRoomItemToGlobalList(defaultCode, defaultCount, isDefault = true)

                for (lobbySnapshot in snapshot.children) {
                    val code = lobbySnapshot.key ?: continue
                    if (code == defaultCode) continue

                    val isPrivate = lobbySnapshot.child("isPrivate").getValue(Boolean::class.java) ?: false
                    if (isPrivate) continue

                    val playersCount = lobbySnapshot.child("players").childrenCount
                    if (playersCount > 0) {
                        addRoomItemToGlobalList(code, playersCount)
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        database.child("lobbies").addValueEventListener(globalRoomsListener!!)
    }

    private fun addRoomItemToGlobalList(code: String, playersCount: Long, isDefault: Boolean = false) {
        val roomView = layoutInflater.inflate(R.layout.item_global_room, containerGlobalRooms, false)
        val tvCode = roomView.findViewById<TextView>(R.id.tvRoomCodeItem)
        tvCode.text = if (isDefault) String.format(Locale.getDefault(), "Public Room: %s", code) else String.format(Locale.getDefault(), "Room: %s", code)
        roomView.findViewById<TextView>(R.id.tvPlayerCountItem).text = String.format(Locale.getDefault(), "%d/4", playersCount)

        roomView.setOnClickListener {
            if (playersCount < 4) {
                overlayGlobalRooms.visibility = View.GONE
                stopListeningToGlobalRooms()
                loadLobbyUI(code, isHost = false)
            } else {
                Toast.makeText(this@MainActivity, "Room is full!", Toast.LENGTH_SHORT).show()
            }
        }
        containerGlobalRooms.addView(roomView)
    }

    private fun stopListeningToGlobalRooms() {
        globalRoomsListener?.let {
            database.child("lobbies").removeEventListener(it)
            globalRoomsListener = null
        }
    }

    private fun updateUsername(newName: String) {
        val userId = auth.currentUser?.uid ?: return

        firestore.collection("users")
            .whereEqualTo("username", newName)
            .get()
            .addOnSuccessListener { documents ->
                if (!documents.isEmpty) {
                    Toast.makeText(this, "Username already taken!", Toast.LENGTH_SHORT).show()
                } else {
                    firestore.collection("users").document(userId)
                        .update("username", newName)
                        .addOnSuccessListener {
                            currentUsername = newName
                            tvCurrentUsername.text = newName
                            updateUsernameInLobby(newName)
                            Toast.makeText(this, "Username updated!", Toast.LENGTH_SHORT).show()
                        }
                }
            }
            .addOnFailureListener {
                Toast.makeText(this, "Error checking username", Toast.LENGTH_SHORT).show()
            }
    }

    private fun updateUsernameInLobby(newName: String) {
        val userId = auth.currentUser?.uid ?: return
        val currentLobbyId = lobbyId ?: return

        database.child("lobbies").child(currentLobbyId)
            .child("players").child(userId)
            .child("username").setValue(newName)
    }

    private fun loadLobbyUI(code: String, isHost: Boolean) {
        this.lobbyId = code
        if (isHost) {
            setContentView(R.layout.hostwaiting_lobby)
            setupLobbyColorLogic()
            setupHostWaitingLobbyUI()
        } else {
            setContentView(R.layout.waiting_lobby)
            setupLobbyColorLogic()
            setupWaitingLobbyUI()
        }

        findViewById<TextView>(R.id.tvDisplayRoomCode)?.text = code

        val userId = auth.currentUser?.uid ?: return
        val userProfile = mapOf(
            "username" to (currentUsername ?: "Player"),
            "ready" to isHost,
            "score" to 0,
            "lives" to 3,
            "isOut" to false,
            "color" to "None",
            "joinedAt" to ServerValue.TIMESTAMP
        )
        database.child("lobbies").child(code).child("players").child(userId).setValue(userProfile)
            .addOnSuccessListener {
                listenToLobbyChanges(code)
            }
    }

    private fun setupLobbyColorLogic() {
        val colorViews = mapOf(
            "Red" to R.id.colorRed, "Green" to R.id.colorGreen, "Orange" to R.id.colorOrange,
            "Yellow" to R.id.colorYellow, "Cyan" to R.id.colorCyan, "Pink" to R.id.colorPink
        )

        for ((colorName, viewId) in colorViews) {
            val colorBtn = findViewById<View>(viewId)
            colorBtn?.setOnClickListener {
                if (lobbyId == null) return@setOnClickListener

                if (currentlyTakenColors.contains(colorName) && colorName != selectedColor) {
                    Toast.makeText(this, String.format(Locale.getDefault(), "%s already taken!", colorName), Toast.LENGTH_SHORT).show()
                } else {
                    selectedColor = colorName
                    updatePlayerColor(colorName)
                    Toast.makeText(this, "Selected: $colorName", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun setupWaitingLobbyUI() {
        findViewById<Button>(R.id.btnReady).setOnClickListener {
            if (selectedColor == null) {
                Toast.makeText(this, "Select a color first!", Toast.LENGTH_SHORT).show()
            } else {
                val userId = auth.currentUser?.uid ?: return@setOnClickListener
                database.child("lobbies").child(lobbyId!!).child("players").child(userId)
                    .child("ready").setValue(true)
            }
        }

        findViewById<View>(R.id.tvLeaveRoom).setOnClickListener {
            removePlayerFromLobby()
            stopListeningToLobby()
            lobbyId = null
            selectedColor = null
            initLobby()
        }
    }

    private fun setupHostWaitingLobbyUI() {
        findViewById<Button>(R.id.btnStartGame)?.setOnClickListener {
            database.child("lobbies").child(lobbyId!!).child("status").setValue("started")
        }

        findViewById<View>(R.id.tvLeaveRoom).setOnClickListener {
            removePlayerFromLobby()
            stopListeningToLobby()
            lobbyId = null
            selectedColor = null
            initLobby()
        }
    }

    private fun listenToLobbyChanges(code: String) {
        val currentUserId = auth.currentUser?.uid ?: return
        val lobbyRef = database.child("lobbies").child(code)

        lobbyListener = lobbyRef.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) return

                val status = snapshot.child("status").value.toString()
                val playersSnap = snapshot.child("players")
                val count = playersSnap.childrenCount

                if (count == 0L) {
                    lobbyRef.removeValue()
                    return
                }

                if (status == "started") {
                    startGame()
                    return
                }

                if (status == "finished") {
                    showFinalResults(snapshot.child("players"))
                    return
                }

                val currentHostId = snapshot.child("hostId").value as? String
                if (currentUserId == currentHostId) {
                    if (contentViewResId != R.layout.hostwaiting_lobby) {
                        setContentView(R.layout.hostwaiting_lobby)
                        setupLobbyColorLogic()
                        setupHostWaitingLobbyUI()
                        findViewById<TextView>(R.id.tvDisplayRoomCode)?.text = code
                    }
                } else {
                    if (contentViewResId != R.layout.waiting_lobby) {
                        setContentView(R.layout.waiting_lobby)
                        setupLobbyColorLogic()
                        setupWaitingLobbyUI()
                        findViewById<TextView>(R.id.tvDisplayRoomCode)?.text = code
                    }
                }

                updatePlayerListUI(playersSnap, currentUserId, currentUserId == currentHostId, currentHostId ?: "")

                if (currentUserId == currentHostId) {
                    val allReady = playersSnap.children.all { 
                        (it.child("ready").value as? Boolean == true) && 
                        (it.child("color").value as? String != "None") 
                    }
                    findViewById<Button>(R.id.btnStartGame)?.isEnabled = allReady && count >= 2
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private var contentViewResId: Int = 0
    override fun setContentView(layoutResID: Int) {
        super.setContentView(layoutResID)
        contentViewResId = layoutResID
    }

    private fun updatePlayerListUI(playersSnap: DataSnapshot, currentUserId: String, isHost: Boolean, hostId: String) {
        val container = findViewById<LinearLayout>(R.id.containerPlayerList) ?: return
        container.removeAllViews()
        currentlyTakenColors.clear()

        val count = playersSnap.childrenCount
        findViewById<TextView>(R.id.txtPlayerCount)?.text = String.format(Locale.getDefault(), "%d/4", count)

        for (playerSnap in playersSnap.children) {
            val pId = playerSnap.key
            val name = playerSnap.child("username").value as? String ?: "Player"
            val ready = playerSnap.child("ready").value as? Boolean ?: false
            val color = playerSnap.child("color").value as? String ?: "None"

            if (color != "None") currentlyTakenColors.add(color)

            val tv = TextView(this@MainActivity).apply {
                val isPlayerHost = (pId == hostId)
                text = if (isPlayerHost) "$name (Host 👑): $color ${if (ready) "✓" else ""}" else "$name: $color ${if (ready) "✓" else ""}"
                textSize = 18f
                setTextColor(if (isPlayerHost) Color.parseColor("#FFD700") else if (pId == currentUserId) Color.YELLOW else Color.WHITE)
                setPadding(0, 10, 0, 10)
            }
            container.addView(tv)
        }
        updateTakenColorsUI(currentlyTakenColors)
    }

    private fun startGame() {
        setContentView(R.layout.game_page)

        val gameView = findViewById<GameView>(R.id.snakeGameView)
        val scoreText = findViewById<TextView>(R.id.scoreText)
        val roomCodeText = findViewById<TextView>(R.id.tvRoomCodeInGame)
        val timerText = findViewById<TextView>(R.id.timerText)
        val livesText = findViewById<TextView>(R.id.livesText)
        val tvStartCountdown = findViewById<TextView>(R.id.tvStartCountdown)

        roomCodeText?.text = String.format(Locale.getDefault(), "CODE: %s", lobbyId ?: "----")

        lives = 3
        score = 0
        secondsRemaining = 300
        scoreText?.text = "POINTS: 0"
        updateLivesUI(livesText)
        updateTimerUI(timerText)
        
        val userId = auth.currentUser?.uid ?: return
        val room = lobbyId ?: return

        database.child("lobbies").child(room).child("players").get().addOnSuccessListener { snapshot ->
            val playerIds = snapshot.children.mapNotNull { it.key }.sorted()
            val myIndex = playerIds.indexOf(userId).coerceAtLeast(0)
            gameView?.setPlayerIndex(myIndex)
            gameView?.initSnake(myIndex)
        }

        database.child("lobbies").child(room).child("players").child(userId).apply {
            child("score").setValue(0)
            child("lives").setValue(3)
            child("isOut").setValue(false)
            child("points").removeValue()
        }

        gameView?.setSnakeColor(selectedColor)

        gameView?.onFoodHit = { if (!isQuizActive) showQuizOverlay(lobbyId ?: "") }

        gameView?.onWallCollision = {
            lives--
            updateLivesUI(livesText)
            database.child("lobbies").child(room).child("players").child(userId).child("lives").setValue(lives)
            if (lives <= 0) handlePlayerOut() else {
                Toast.makeText(this, String.format(Locale.getDefault(), "Hit wall! Lives: %d", lives), Toast.LENGTH_SHORT).show()
                gameView.initSnake()
            }
        }

        gameView?.onGameOver = {
            lives = 0
            updateLivesUI(livesText)
            database.child("lobbies").child(room).child("players").child(userId).child("lives").setValue(0)
            handlePlayerOut()
        }

        gameView?.onSnakeMoved = { points ->
            if (lives > 0) database.child("lobbies").child(room).child("players").child(userId).child("points").setValue(points)
        }

        findViewById<View>(R.id.btnUp).setOnClickListener { gameView?.setDirection(GameView.Direction.UP) }
        findViewById<View>(R.id.btnDown).setOnClickListener { gameView?.setDirection(GameView.Direction.DOWN) }
        findViewById<View>(R.id.btnLeft).setOnClickListener { gameView?.setDirection(GameView.Direction.LEFT) }
        findViewById<View>(R.id.btnRight).setOnClickListener { gameView?.setDirection(GameView.Direction.RIGHT) }

        val foodRef = database.child("lobbies").child(room).child("food")
        database.child("lobbies").child(room).child("hostId").get().addOnSuccessListener { hostIdSnap ->
            if (hostIdSnap.value == userId) {
                foodRef.get().addOnSuccessListener { foodSnap ->
                    if (!foodSnap.exists()) {
                        gameView?.spawnFood()
                        foodRef.setValue(mapOf("x" to (gameView?.foodX ?: 200f), "y" to (gameView?.foodY ?: 200f), "status" to "active", "lockedBy" to ""))
                    }
                }
            }
        }

        foodListener = foodRef.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val x = snapshot.child("x").getValue(Float::class.java) ?: -100f
                val y = snapshot.child("y").getValue(Float::class.java) ?: -100f
                val status = snapshot.child("status").getValue(String::class.java) ?: "active"
                val lockedBy = snapshot.child("lockedBy").getValue(String::class.java) ?: ""
                gameView?.setFoodPosition(x, y)
                gameView?.setFoodStatus(status, lockedBy == auth.currentUser?.uid)
                
                if (status == "locked") {
                    gameView?.pauseGame()
                } else if (status == "active" && lives > 0 && !isQuizActive) {
                    gameView?.resumeGame()
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        })

        playersPositionListener = database.child("lobbies").child(room).child("players")
            .addValueEventListener(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val otherSnakes = mutableListOf<SnakeData>()
                    var allOut = true
                    for (playerSnapshot in snapshot.children) {
                        val uid = playerSnapshot.key
                        val isOut = playerSnapshot.child("isOut").getValue(Boolean::class.java) ?: false
                        if (!isOut) allOut = false
                        if (uid == userId) continue
                        val name = playerSnapshot.child("username").getValue(String::class.java) ?: "Player"
                        val color = playerSnapshot.child("color").getValue(String::class.java) ?: "None"
                        val pScore = playerSnapshot.child("score").getValue(Long::class.java)?.toInt() ?: 0
                        val points = mutableListOf<Pair<Float, Float>>()
                        for (pSnap in playerSnapshot.child("points").children) {
                            points.add(Pair(pSnap.child("first").getValue(Float::class.java) ?: 0f, pSnap.child("second").getValue(Float::class.java) ?: 0f))
                        }
                        if (points.isNotEmpty() && !isOut) otherSnakes.add(SnakeData(points, color, name, pScore))
                    }
                    gameView?.updatePlayers(otherSnakes)
                    if (allOut) checkAndFinishGame()
                }
                override fun onCancelled(error: DatabaseError) {}
            })

        tvStartCountdown?.visibility = View.VISIBLE
        var preSeconds = 3
        val preHandler = Handler(Looper.getMainLooper())
        preHandler.post(object : Runnable {
            override fun run() {
                if (preSeconds > 0) {
                    tvStartCountdown?.text = preSeconds.toString()
                    preSeconds--
                    preHandler.postDelayed(this, 1000)
                } else {
                    tvStartCountdown?.visibility = View.GONE
                    gameView?.startGame()
                    startGameTimer(timerText)
                    listenToLiveRankings()
                }
            }
        })
    }

    private fun handlePlayerOut() {
        val userId = auth.currentUser?.uid ?: return
        val room = lobbyId ?: return
        database.child("lobbies").child(room).child("players").child(userId).apply {
            child("isOut").setValue(true)
            child("points").removeValue()
        }
        val gameView = findViewById<GameView>(R.id.snakeGameView)
        gameView?.pauseGame()
        gameView?.snakePoints?.clear()
        
        firestore.collection("users").document(userId).get().addOnSuccessListener { snap ->
            val total = snap.getLong("totalScore") ?: 0L
            firestore.collection("users").document(userId).update("totalScore", total + score)
        }
    }

    private fun checkAndFinishGame() {
        val room = lobbyId ?: return
        val userId = auth.currentUser?.uid ?: return
        database.child("lobbies").child(room).child("hostId").get().addOnSuccessListener { snap ->
            if (snap.value == userId) database.child("lobbies").child(room).child("status").setValue("finished")
        }
    }

    private fun showQuizOverlay(roomCode: String) {
        if (isQuizActive || roomCode.isEmpty() || lives <= 0) return
        val gameView = findViewById<GameView>(R.id.snakeGameView)
        gameView.pauseGame()
        val userId = auth.currentUser?.uid ?: return
        val foodRef = database.child("lobbies").child(roomCode).child("food")

        foodRef.runTransaction(object : Transaction.Handler {
            override fun doTransaction(data: MutableData): Transaction.Result {
                if ((data.child("status").getValue(String::class.java) ?: "active") == "active") {
                    data.child("status").value = "locked"
                    data.child("lockedBy").value = userId
                    return Transaction.success(data)
                }
                return Transaction.abort()
            }
            override fun onComplete(error: DatabaseError?, committed: Boolean, snapshot: DataSnapshot?) {
                if (committed) {
                    showQuiz { correct ->
                        if (correct) {
                            score += 10
                            findViewById<TextView>(R.id.scoreText)?.text = "POINTS: $score"
                            updatePlayerScore(score)
                            gameView.processFoodResult(true)
                            gameView.spawnFood()
                            foodRef.setValue(mapOf("x" to gameView.foodX, "y" to gameView.foodY, "status" to "active", "lockedBy" to ""))
                        } else {
                            lives--
                            updateLivesUI(findViewById(R.id.livesText))
                            database.child("lobbies").child(lobbyId!!).child("players").child(userId).child("lives").setValue(lives)
                            gameView.isStunned = true
                            if (lives <= 0) handlePlayerOut() else {
                                gameView.processFoodResult(false)
                                // Reposition food and unlock it
                                gameView.spawnFood()
                                foodRef.setValue(mapOf("x" to gameView.foodX, "y" to gameView.foodY, "status" to "active", "lockedBy" to ""))
                                Handler(Looper.getMainLooper()).postDelayed({ gameView.isStunned = false }, 3000)
                            }
                        }
                    }
                } else gameView.resumeGame()
            }
        })
    }

    private fun listenToLiveRankings() {
        val room = lobbyId ?: return
        val tvLiveRank = findViewById<TextView>(R.id.tvLiveRank) ?: return
        liveRankListener?.let { database.child("lobbies").child(room).child("players").removeEventListener(it) }
        liveRankListener = database.child("lobbies").child(room).child("players").addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val players = snapshot.children.map { 
                    SnakeData(emptyList(), "None", it.child("username").value as? String ?: "Anon", (it.child("score").value as? Long)?.toInt() ?: 0)
                }.sortedByDescending { it.score }
                val builder = StringBuilder()
                players.forEachIndexed { i, s -> builder.append("${i + 1}. ${s.name}: ${s.score}\n") }
                tvLiveRank.text = builder.toString().trim()
            }
            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun updatePlayerScore(newScore: Int) {
        val userId = auth.currentUser?.uid ?: return
        val room = lobbyId ?: return
        database.child("lobbies").child(room).child("players").child(userId).child("score").setValue(newScore)
    }

    private fun showQuiz(onComplete: (Boolean) -> Unit) {
        isQuizActive = true
        val quizContainer = findViewById<View>(R.id.quizContainer) ?: return
        quizContainer.visibility = View.VISIBLE
        val q = if (questionsList.isNotEmpty()) questionsList.random() else Question("Error", listOf("A", "B", "C", "D"), 0)
        val correctText = q.options[q.answer]
        val shuffled = q.options.shuffled()
        val newIndex = shuffled.indexOf(correctText)
        val tvQuestion = findViewById<TextView>(R.id.tvQuizQuestion)
        quizSecondsLeft = 10
        quizTimerRunnable?.let { quizTimerHandler.removeCallbacks(it) }
        quizTimerRunnable = object : Runnable {
            override fun run() {
                if (quizSecondsLeft > 0) {
                    tvQuestion?.text = "(${quizSecondsLeft}s) ${q.question}"
                    quizSecondsLeft--
                    quizTimerHandler.postDelayed(this, 1000)
                } else {
                    quizContainer.visibility = View.GONE
                    isQuizActive = false
                    onComplete(false)
                }
            }
        }
        quizTimerHandler.post(quizTimerRunnable!!)
        val btns = listOf(findViewById<Button>(R.id.btnOption1), findViewById<Button>(R.id.btnOption2), findViewById<Button>(R.id.btnOption3), findViewById<Button>(R.id.btnOption4))
        for (i in 0 until 4) {
            btns[i]?.text = shuffled.getOrNull(i) ?: ""
            btns[i]?.setOnClickListener {
                quizTimerRunnable?.let { quizTimerHandler.removeCallbacks(it) }
                quizContainer.visibility = View.GONE
                isQuizActive = false
                onComplete(i == newIndex)
            }
        }
    }

    private fun updateLivesUI(livesText: TextView?) {
        var hearts = ""
        repeat(Math.max(0, lives)) { hearts += "❤️ " }
        livesText?.text = hearts.trim()
    }

    private fun updateTimerUI(timerText: TextView?) {
        val mins = secondsRemaining / 60
        val secs = secondsRemaining % 60
        timerText?.text = String.format(Locale.getDefault(), "%02d:%02d", mins, secs)
        timerText?.setTextColor(if (secondsRemaining < 30) Color.RED else Color.GREEN)
    }

    private fun startGameTimer(timerText: TextView?) {
        gameTimerRunnable?.let { gameTimerHandler.removeCallbacks(it) }
        gameTimerRunnable = object : Runnable {
            override fun run() {
                if (secondsRemaining > 0) {
                    secondsRemaining--
                    updateTimerUI(timerText)
                    gameTimerHandler.postDelayed(this, 1000)
                } else {
                    val userId = auth.currentUser?.uid ?: return
                    val room = lobbyId ?: return
                    database.child("lobbies").child(room).child("players").child(userId).child("isOut").setValue(true)
                }
            }
        }
        gameTimerHandler.post(gameTimerRunnable!!)
    }

    private fun showFinalResults(playersSnap: DataSnapshot) {
        gameTimerRunnable?.let { gameTimerHandler.removeCallbacks(it) }
        quizTimerRunnable?.let { quizTimerHandler.removeCallbacks(it) }
        isQuizActive = false
        findViewById<View>(R.id.quizContainer)?.visibility = View.GONE
        findViewById<GameView>(R.id.snakeGameView)?.pauseGame()
        val leaderboardContainer = findViewById<View>(R.id.leaderboardContainer)
        val rankText = findViewById<TextView>(R.id.rankText)
        leaderboardContainer?.visibility = View.VISIBLE
        val players = playersSnap.children.map { 
            SnakeData(emptyList(), "None", it.child("username").value as? String ?: "Anon", (it.child("score").value as? Long)?.toInt() ?: 0)
        }.sortedByDescending { it.score }
        val builder = StringBuilder()
        players.forEachIndexed { i, s -> builder.append("${i + 1}. ${s.name}: ${s.score} pts\n") }
        rankText?.text = builder.toString()
        findViewById<Button>(R.id.btnReplay)?.setOnClickListener {
            leaderboardContainer?.visibility = View.GONE
            initLobby()
        }
        findViewById<Button>(R.id.btnExit)?.setOnClickListener {
            removePlayerFromLobby()
            stopListeningToLobby()
            initLobby()
        }
    }

    private fun updatePlayerColor(color: String) {
        val userId = auth.currentUser?.uid ?: return
        val currentLobbyId = lobbyId ?: return
        database.child("lobbies").child(currentLobbyId).child("players").child(userId).child("color").setValue(color)
    }

    private fun removePlayerFromLobby() {
        val userId = auth.currentUser?.uid ?: return
        val currentLobbyId = lobbyId ?: return
        database.child("lobbies").child(currentLobbyId).child("players").child(userId).removeValue()
    }

    private fun stopListeningToLobby() {
        lobbyId?.let { id ->
            lobbyListener?.let { database.child("lobbies").child(id).removeEventListener(it) }
            liveRankListener?.let { database.child("lobbies").child(id).child("players").removeEventListener(it) }
            foodListener?.let { database.child("lobbies").child(id).child("food").removeEventListener(it) }
            playersPositionListener?.let { database.child("lobbies").child(id).child("players").removeEventListener(it) }
        }
        lobbyListener = null
        liveRankListener = null
        foodListener = null
        playersPositionListener = null
    }

    private fun updateTakenColorsUI(takenColors: Set<String>) {
        val names = listOf("Red", "Green", "Orange", "Yellow", "Cyan", "Pink")
        val xIds = mapOf("Red" to R.id.takenRed, "Green" to R.id.takenGreen, "Orange" to R.id.takenOrange, "Yellow" to R.id.takenYellow, "Cyan" to R.id.takenCyan, "Pink" to R.id.takenPink)
        val checkIds = mapOf("Red" to R.id.checkRed, "Green" to R.id.checkGreen, "Orange" to R.id.checkOrange, "Yellow" to R.id.checkYellow, "Cyan" to R.id.checkCyan, "Pink" to R.id.checkPink)
        val btnIds = mapOf("Red" to R.id.colorRed, "Green" to R.id.colorGreen, "Orange" to R.id.colorOrange, "Yellow" to R.id.colorYellow, "Cyan" to R.id.colorCyan, "Pink" to R.id.colorPink)
        for (n in names) {
            val isTaken = takenColors.contains(n)
            val isMe = (n == selectedColor)
            findViewById<View>(xIds[n] ?: 0)?.visibility = if (isTaken && !isMe) View.VISIBLE else View.GONE
            findViewById<View>(checkIds[n] ?: 0)?.visibility = if (isMe) View.VISIBLE else View.GONE
            val btn = findViewById<View>(btnIds[n] ?: 0)
            btn?.isEnabled = !isTaken || isMe
            btn?.alpha = if (isTaken && !isMe) 0.4f else 1.0f
        }
    }

    private fun hideKeyboard() {
        val view = this.currentFocus
        if (view != null) (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(view.windowToken, 0)
    }

    override fun onDestroy() {
        super.onDestroy()
        userListener?.remove()
        stopListeningToLobby()
        stopListeningToGlobalRooms()
    }
}
