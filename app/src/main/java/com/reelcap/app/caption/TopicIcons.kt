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
        "trending-up" to Lucide.TrendingUp, "trending-down" to Lucide.TrendingDown, "flame" to Lucide.Flame, "triangle-alert" to Lucide.TriangleAlert,
        "lock" to Lucide.Lock, "brain" to Lucide.Brain, "gift" to Lucide.Gift,
        "building-2" to Lucide.Building2, "mountain" to Lucide.Mountain, "camera" to Lucide.Camera,
        "sparkles" to Lucide.Sparkles, "palette" to Lucide.Palette, "scissors" to Lucide.Scissors,
        "globe" to Lucide.Globe, "moon" to Lucide.Moon, "sun" to Lucide.Sun,
        "cpu" to Lucide.Cpu, "bot" to Lucide.Bot, "film" to Lucide.Film,
        "tv" to Lucide.Tv, "mic" to Lucide.Mic, "headphones" to Lucide.Headphones,
        "smile" to Lucide.Smile, "zap" to Lucide.Zap, "star" to Lucide.Star,
        "bell" to Lucide.Bell, "timer" to Lucide.Timer, "crown" to Lucide.Crown,
        "mail" to Lucide.Mail, "gamepad-2" to Lucide.Gamepad2, "paw-print" to Lucide.PawPrint,
        "baby" to Lucide.Baby, "shirt" to Lucide.Shirt, "map-pin" to Lucide.MapPin,
        "map" to Lucide.Map, "bike" to Lucide.Bike, "medal" to Lucide.Medal,
        "chef-hat" to Lucide.ChefHat, "pizza" to Lucide.Pizza, "cake" to Lucide.Cake,
        "soup" to Lucide.Soup, "apple" to Lucide.Apple, "salad" to Lucide.Salad,
        "bed" to Lucide.Bed, "stethoscope" to Lucide.Stethoscope, "pill" to Lucide.Pill,
        "pen-tool" to Lucide.PenTool, "paintbrush" to Lucide.Paintbrush, "hammer" to Lucide.Hammer,
        "flower-2" to Lucide.Flower2, "tree-pine" to Lucide.TreePine, "sprout" to Lucide.Sprout,
        "waves" to Lucide.Waves, "tent" to Lucide.Tent, "shield" to Lucide.Shield,
        "landmark" to Lucide.Landmark, "piggy-bank" to Lucide.PiggyBank, "bitcoin" to Lucide.Bitcoin,
        "message-circle" to Lucide.MessageCircle, "flask-conical" to Lucide.FlaskConical, "languages" to Lucide.Languages,
        "hand-heart" to Lucide.HandHeart, "footprints" to Lucide.Footprints, "gem" to Lucide.Gem,
        "shopping-cart" to Lucide.ShoppingCart, "key" to Lucide.Key, "volleyball" to Lucide.Volleyball,
        "train-front" to Lucide.TrainFront, "droplets" to Lucide.Droplets, "badge-check" to Lucide.BadgeCheck,
    )
    private val byName = all.toMap()
    private val cache = HashMap<String, List<Path>>()

    fun has(name: String) = name in byName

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

    private val measure = android.graphics.PathMeasure()
    private val part = Path()

    /** Like [draw], but only as far as [k] (0..1): every stroke of the icon draws itself, one just after another. */
    @Synchronized
    fun drawPart(c: Canvas, name: String, cx: Float, cy: Float, size: Float, paint: Paint, k: Float) {
        if (k >= 1f) return draw(c, name, cx, cy, size, paint)
        if (k <= 0f) return
        val s = size / 24f
        c.save()
        c.translate(cx - size / 2f, cy - size / 2f)
        c.scale(s, s)
        val sw = paint.strokeWidth
        paint.strokeWidth = sw / s
        val all = paths(name)
        val lag = 0.35f / all.size.coerceAtLeast(1)
        all.forEachIndexed { i, p ->
            val own = ((k - i * lag) / 0.65f).coerceIn(0f, 1f)
            if (own <= 0f) return@forEachIndexed
            measure.setPath(p, false)
            do {
                part.reset()
                measure.getSegment(0f, measure.length * own, part, true)
                c.drawPath(part, paint)
            } while (measure.nextContour())
        }
        paint.strokeWidth = sw
        c.restore()
    }
}
