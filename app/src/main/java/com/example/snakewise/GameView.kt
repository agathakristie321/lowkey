package com.example.snakewise

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import kotlin.random.Random

data class SnakeData(val points: List<Pair<Float, Float>>, val colorName: String, val name: String, val score: Int)

class GameView(context: Context, attrs: AttributeSet) : View(context, attrs) {
    enum class Direction { UP, DOWN, LEFT, RIGHT }

    private var headColor = Color.GREEN
    private var bodyColor = Color.parseColor("#66FF66")

    private val paintHead = Paint().apply { color = headColor }
    private val paintBody = Paint().apply { color = bodyColor }
    
    private val paintAppleRed = Paint().apply { color = Color.RED }
    private val paintLocked = Paint().apply { color = Color.GRAY }
    
    private val paintGrid = Paint().apply {
        color = Color.parseColor("#33FFFFFF")
        strokeWidth = 1f
    }

    private val paintText = Paint().apply {
        color = Color.WHITE
        textSize = 28f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    var snakePoints = mutableListOf<Pair<Float, Float>>()
    var foodX = -100f // Initialize to off-screen
    var foodY = -100f
    
    private var foodStatus = "active"
    private var isFoodLockedByMe = false
    private var playerIndex = 0

    private val otherSnakes = mutableListOf<SnakeData>()

    var currentDirection = Direction.RIGHT
    var isGameOver = false
    var isPaused = true
    var isStunned = false

    var onFoodHit: (() -> Unit)? = null
    var onGameOver: (() -> Unit)? = null
    var onWallCollision: (() -> Unit)? = null
    var onSnakeMoved: ((List<Pair<Float, Float>>) -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())
    private val moveRunnable = object : Runnable {
        override fun run() {
            if (!isPaused && !isGameOver) {
                if (width > 0 && height > 0) {
                    moveSnake()
                    invalidate()
                }
                handler.postDelayed(this, 150)
            }
        }
    }

    fun setPlayerIndex(index: Int) {
        this.playerIndex = index
    }

    fun initSnake(index: Int = this.playerIndex) {
        this.playerIndex = index
        snakePoints.clear()
        
        if (width <= 0 || height <= 0) return

        val density = context.resources.displayMetrics.density
        val padding = 60 * density // 60dp padding from edges
        val startX: Float
        val startY: Float
        
        // Define 4 starting positions for 4 players
        when (index % 4) {
            0 -> { // Top Left
                startX = padding
                startY = (height / 4 / 40 * 40).toFloat()
                currentDirection = Direction.RIGHT
            }
            1 -> { // Top Right
                startX = (width - padding - 120).coerceAtLeast(padding)
                startY = (height / 4 / 40 * 40).toFloat()
                currentDirection = Direction.LEFT
            }
            2 -> { // Bottom Left
                startX = padding
                startY = (height * 3 / 4 / 40 * 40).toFloat()
                currentDirection = Direction.RIGHT
            }
            3 -> { // Bottom Right
                startX = (width - padding - 120).coerceAtLeast(padding)
                startY = (height * 3 / 4 / 40 * 40).toFloat()
                currentDirection = Direction.LEFT
            }
            else -> {
                startX = padding
                startY = (height / 2 / 40 * 40).toFloat()
                currentDirection = Direction.RIGHT
            }
        }

        // Snap to grid
        val snappedStartX = (startX / 40).toInt() * 40f
        val snappedStartY = (startY / 40).toInt() * 40f

        if (currentDirection == Direction.RIGHT) {
            snakePoints.add(Pair(snappedStartX + 80f, snappedStartY))
            snakePoints.add(Pair(snappedStartX + 40f, snappedStartY))
            snakePoints.add(Pair(snappedStartX, snappedStartY))
        } else {
            snakePoints.add(Pair(snappedStartX, snappedStartY))
            snakePoints.add(Pair(snappedStartX + 40f, snappedStartY))
            snakePoints.add(Pair(snappedStartX + 80f, snappedStartY))
        }
        
        onSnakeMoved?.invoke(snakePoints)
        invalidate()
    }

    fun setSnakeColor(colorName: String?) {
        val colors = getColorsForName(colorName)
        headColor = colors.first
        bodyColor = colors.second
        paintHead.color = headColor
        paintBody.color = bodyColor
        invalidate()
    }

    private fun getColorsForName(colorName: String?): Pair<Int, Int> {
        return when (colorName) {
            "Red" -> Color.RED to Color.parseColor("#FF6666")
            "Green" -> Color.GREEN to Color.parseColor("#66FF66")
            "Orange" -> Color.parseColor("#FFA500") to Color.parseColor("#FFCC66")
            "Yellow" -> Color.YELLOW to Color.parseColor("#FFFF66")
            "Cyan" -> Color.CYAN to Color.parseColor("#66FFFF")
            "Pink" -> Color.parseColor("#FF1493") to Color.parseColor("#FF69B4")
            else -> Color.GREEN to Color.parseColor("#66FF66")
        }
    }

    fun setFoodStatus(status: String, lockedByMe: Boolean) {
        this.foodStatus = status
        this.isFoodLockedByMe = lockedByMe
        invalidate()
    }

    fun setFoodPosition(x: Float, y: Float) {
        this.foodX = x
        this.foodY = y
        invalidate()
    }

    fun updatePlayers(snakes: List<SnakeData>) {
        this.otherSnakes.clear()
        this.otherSnakes.addAll(snakes)
        invalidate()
    }

    private fun moveSnake() {
        if (isStunned || snakePoints.isEmpty() || width <= 0 || height <= 0) return

        val head = snakePoints[0]
        var newX = head.first
        var newY = head.second

        when (currentDirection) {
            Direction.UP -> newY -= 40
            Direction.DOWN -> newY += 40
            Direction.LEFT -> newX -= 40
            Direction.RIGHT -> newX += 40
        }

        // Check wall collisions
        if (newX < 0 || newX >= width || newY < 0 || newY >= height) {
            onWallCollision?.invoke()
            return
        }

        // Check self collisions
        val newHead = Pair(newX, newY)
        if (snakePoints.contains(newHead)) {
            handleGameOver()
            return
        }

        // Check collisions with other snakes
        for (other in otherSnakes) {
            if (other.points.contains(newHead)) {
                handleGameOver()
                return
            }
        }

        // Check food collision
        if (Math.abs(newX - foodX) < 5 && Math.abs(newY - foodY) < 5) {
            if (foodStatus == "active") {
                onFoodHit?.invoke()
            }
            return // Wait for quiz result
        }

        // Add new head
        snakePoints.add(0, newHead)
        // Remove tail
        snakePoints.removeAt(snakePoints.size - 1)
        onSnakeMoved?.invoke(snakePoints)
    }

    fun processFoodResult(correct: Boolean) {
        if (correct) {
            val head = snakePoints[0]
            var newX = head.first
            var newY = head.second
            when (currentDirection) {
                Direction.UP -> newY -= 40
                Direction.DOWN -> newY += 40
                Direction.LEFT -> newX -= 40
                Direction.RIGHT -> newX += 40
            }
            snakePoints.add(0, Pair(newX, newY))
            onSnakeMoved?.invoke(snakePoints)
        }
        invalidate()
    }

    private fun handleGameOver() {
        isGameOver = true
        isPaused = true
        onGameOver?.invoke()
    }

    fun spawnFood() {
        if (width <= 0 || height <= 0) return
        
        val density = context.resources.displayMetrics.density
        val topPaddingPx = (80 * density).toInt() // Avoid HUD at the top
        val rightPaddingPx = (170 * density).toInt() // Avoid leaderboard on the right
        val bottomPaddingPx = (20 * density).toInt()
        val leftPaddingPx = (20 * density).toInt()

        val playableWidth = width - leftPaddingPx - rightPaddingPx
        val playableHeight = height - topPaddingPx - bottomPaddingPx

        if (playableWidth <= 40 || playableHeight <= 40) {
            // Fallback if space is too tight
            foodX = (Random.nextInt(Math.max(1, width / 40)) * 40).toFloat()
            foodY = (Random.nextInt(Math.max(1, height / 40)) * 40).toFloat()
            return
        }

        val gridWidth = playableWidth / 40
        val gridHeight = playableHeight / 40

        do {
            foodX = leftPaddingPx + (Random.nextInt(gridWidth) * 40).toFloat()
            foodY = topPaddingPx + (Random.nextInt(gridHeight) * 40).toFloat()
            // Align to 40px grid
            foodX = (foodX / 40).toInt() * 40f
            foodY = (foodY / 40).toInt() * 40f
        } while (snakePoints.contains(Pair(foodX, foodY)))
    }

    fun setDirection(direction: Direction) {
        if (direction == Direction.UP && currentDirection == Direction.DOWN) return
        if (direction == Direction.DOWN && currentDirection == Direction.UP) return
        if (direction == Direction.LEFT && currentDirection == Direction.RIGHT) return
        if (direction == Direction.RIGHT && currentDirection == Direction.LEFT) return
        currentDirection = direction
    }

    fun startGame() {
        isPaused = false
        isGameOver = false
        handler.removeCallbacks(moveRunnable)
        handler.post(moveRunnable)
    }

    fun pauseGame() {
        isPaused = true
    }

    fun resumeGame() {
        if (!isGameOver) {
            isPaused = false
            handler.removeCallbacks(moveRunnable)
            handler.post(moveRunnable)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (changed && width > 0 && height > 0) {
            if (foodX < 0) spawnFood()
            if (snakePoints.isEmpty()) initSnake(playerIndex)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // Draw Grid
        for (x in 0..width step 40) {
            canvas.drawLine(x.toFloat(), 0f, x.toFloat(), height.toFloat(), paintGrid)
        }
        for (y in 0..height step 40) {
            canvas.drawLine(0f, y.toFloat(), width.toFloat(), y.toFloat(), paintGrid)
        }

        // Only draw food if it's within bounds
        if (foodX >= 0 && foodY >= 0) {
            if (foodStatus == "active") {
                canvas.drawRect(foodX + 1, foodY + 1, foodX + 39f, foodY + 39f, paintAppleRed)
            } else {
                canvas.drawRect(foodX + 1, foodY + 1, foodX + 39f, foodY + 39f, paintLocked)
            }
        }

        // Draw other snakes
        for (other in otherSnakes) {
            val colors = getColorsForName(other.colorName)
            val hPaint = Paint().apply { color = colors.first }
            val bPaint = Paint().apply { color = colors.second }
            
            for (i in other.points.indices) {
                val p = other.points[i]
                val paint = if (i == 0) hPaint else bPaint
                canvas.drawRect(p.first + 1, p.second + 1, p.first + 39f, p.second + 39f, paint)
                
                if (i == 0) {
                    canvas.drawText(other.name, p.first + 20f, p.second - 10f, paintText)
                }
            }
        }

        // Draw local snake
        for (i in snakePoints.indices) {
            val paint = if (i == 0) paintHead else paintBody
            val p = snakePoints[i]
            canvas.drawRect(p.first + 1, p.second + 1, p.first + 39f, p.second + 39f, paint)
        }
    }
}
