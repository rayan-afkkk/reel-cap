package com.reelcap.app.caption

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.PathParser
import com.reelcap.app.ui.icons.Lucide
import com.reelcap.app.ui.icons.LucideIcon

/** Icons for topic pop-ups, by the name stored in [com.reelcap.app.data.Graphic.suffix]. */
object TopicIcons {
    val all: List<Pair<String, LucideIcon>> = listOf(
        "lightbulb" to Lucide.Lightbulb, "wallet" to Lucide.Wallet, "briefcase" to Lucide.Briefcase,
        "rocket" to Lucide.Rocket, "users" to Lucide.Users, "store" to Lucide.Store,
        "shopping-bag" to Lucide.ShoppingBag, "smartphone" to Lucide.Smartphone, "laptop" to Lucide.Laptop,
        "code" to Lucide.Code, "coffee" to Lucide.Coffee, "utensils" to Lucide.Utensils,
        "plane" to Lucide.Plane, "car" to Lucide.Car, "dumbbell" to Lucide.Dumbbell,
        "leaf" to Lucide.Leaf, "house" to Lucide.House, "heart" to Lucide.Heart,
        "target" to Lucide.Target, "clock" to Lucide.Clock, "calendar" to Lucide.Calendar,
        "book-open" to Lucide.BookOpen, "graduation-cap" to Lucide.GraduationCap, "trophy" to Lucide.Trophy,
        "trending-up" to Lucide.TrendingUp, "flame" to Lucide.Flame, "triangle-alert" to Lucide.TriangleAlert,
        "lock" to Lucide.Lock, "brain" to Lucide.Brain, "gift" to Lucide.Gift,
        "building-2" to Lucide.Building2, "mountain" to Lucide.Mountain, "camera" to Lucide.Camera,
    )
    private val byName = all.toMap()
    private val cache = HashMap<String, List<Path>>()

    private fun paths(name: String): List<Path> = cache.getOrPut(name) {
        val icon = byName[name] ?: Lucide.Lightbulb
        icon.paths.mapNotNull { runCatching { PathParser.createPathFromPathData(it) }.getOrNull() }
    }

    /** Draws the icon centred on (cx, cy), [size] px square, as round strokes like the app's icons. */
    fun draw(c: Canvas, name: String, cx: Float, cy: Float, size: Float, paint: Paint) {
        val k = size / 24f
        c.save()
        c.translate(cx - size / 2f, cy - size / 2f)
        c.scale(k, k)
        val sw = paint.strokeWidth
        paint.strokeWidth = sw / k
        paths(name).forEach { c.drawPath(it, paint) }
        paint.strokeWidth = sw
        c.restore()
    }
}
