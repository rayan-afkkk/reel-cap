package com.reelcap.app.caption

import com.reelcap.app.data.Graphic
import com.reelcap.app.data.GraphicType
import com.reelcap.app.data.Word
import java.util.UUID

/**
 * Topic pop-ups: when the speaker mentions something (food, a trip, the gym, an exam, a business
 * idea, their dog…), an icon with a short label pops up on that word. Covers the kinds of reels
 * people make everywhere, in English plus common words in Spanish, Portuguese, French, Indonesian, Italian,
 * Hindi/Urdu (Roman and native script) and Arabic.
 * The icon name is kept in [Graphic.suffix] and drawn by [TopicIcons].
 */
object TopicDetector {
    /** A small notification shown around a topic in the Burst design. */
    data class Chip(val text: String, val icon: String, val badge: String? = null)

    /**
     * One kind of thing people talk about. [words] are single trigger words, [phrases] two-word
     * ones ("side hustle"), both space- or comma-separated; [chips] are the notifications that fit it.
     */
    private class Niche(val label: String, val icon: String, val words: String, val chips: List<Chip> = emptyList(), val phrases: String = "")

    private fun c(text: String, icon: String, badge: String? = null) = Chip(text, icon, badge)

    private val NICHES = listOf(
        // ---------------------------------------------------------------- work and money
        Niche("Business idea", "lightbulb", "", listOf(c("New order", "shopping-bag", "3"), c("Payment received", "wallet", "1"), c("Sales up 38%", "trending-up"), c("5 new customers", "users")), "business idea, startup idea"),
        Niche("Side hustle", "rocket", "", listOf(c("First sale!", "rocket"), c("Payment received", "wallet", "1"), c("New client", "users"), c("12 new orders", "shopping-bag", "12")), "side hustle, side business"),
        Niche("Passive income", "wallet", "", listOf(c("Payout sent", "wallet"), c("Earned while you slept", "moon"), c("Sales up 22%", "trending-up"), c("New subscriber", "users", "4")), "passive income"),
        Niche("Small business", "store", "", listOf(c("New order", "shopping-bag", "5"), c("Out for delivery", "car"), c("5-star review", "star"), c("Payment received", "wallet", "1")), "small business, online business, online store"),
        Niche("Money", "wallet", "money cash salary income earnings paisa paise paisay kamai dinero plata dinheiro grana argent uang gaji پیسہ پیسے पैसा पैसे فلوس soldi denaro stipendio", listOf(c("Payment received", "wallet", "1"), c("Salary credited", "landmark"), c("Savings +$200", "piggy-bank"), c("Transfer complete", "badge-check"))),
        Niche("Business", "briefcase", "business karobar company companies negocio negocios empresa negócio bisnis usaha entreprise کاروبار व्यापार azienda aziende impresa imprese", listOf(c("New order", "shopping-bag", "3"), c("Invoice paid", "wallet"), c("Sales up 38%", "trending-up"), c("New lead", "users", "2"))),
        Niche("Startup", "rocket", "startup startups founder founders", listOf(c("Launch day", "rocket"), c("100 sign-ups", "users"), c("Investor replied", "message-circle", "1"), c("Demo booked", "calendar"))),
        Niche("Customers", "users", "customer customers client clients clientes cliente pelanggan clienti", listOf(c("New review", "star", "5"), c("Repeat customer", "heart"), c("New message", "message-circle", "2"), c("New order", "shopping-bag", "1"))),
        Niche("Shop", "store", "shop store dukaan dukan tienda loja toko boutique negozio negozi", listOf(c("New order", "shopping-bag", "5"), c("Sold out", "flame"), c("Restock alert", "bell"), c("5-star review", "star"))),
        Niche("Product", "shopping-bag", "product products brand producto produto produk prodotto prodotti", listOf(c("Sold out", "flame"), c("Restock alert", "bell"), c("New order", "shopping-bag", "7"), c("5-star review", "star"))),
        Niche("Shopping", "shopping-cart", "shopping haul amazon compras belanja", listOf(c("Added to cart", "shopping-cart", "2"), c("Price dropped 30%", "trending-up"), c("Order shipped", "car"), c("Delivered", "badge-check"))),
        Niche("Career", "briefcase", "job jobs career interview promotion naukri trabajo emprego empleo pekerjaan carrière lavoro colloquio", listOf(c("Interview tomorrow", "calendar", "1"), c("Offer received", "badge-check"), c("Promotion!", "trophy"), c("New connection", "users", "3")), "first job, dream job"),
        Niche("Office", "building-2", "office boss coworkers meeting meetings oficina escritório kantor bureau ufficio riunione", listOf(c("Meeting in 5 min", "clock", "1"), c("New email", "mail", "12"), c("Task done", "badge-check"), c("Lunch break", "utensils"))),
        Niche("Team", "users", "team employees staff equipo equipe équipe squadra dipendenti", listOf(c("New hire", "users"), c("Meeting at 3pm", "calendar"), c("Task done", "target"), c("New message", "message-circle", "4"))),
        Niche("Investing", "trending-up", "investing invest investment investments stocks stock shares dividends inversión investimento saham investire investimenti", listOf(c("Portfolio +12%", "trending-up"), c("Dividend received", "wallet", "1"), c("Market opens 9:30", "clock"), c("Order filled", "badge-check")), "stock market"),
        Niche("Crypto", "bitcoin", "crypto bitcoin btc ethereum blockchain", listOf(c("BTC +8%", "trending-up"), c("Price alert", "bell", "1"), c("Wallet connected", "key"), c("Transfer complete", "badge-check"))),
        Niche("Savings", "piggy-bank", "savings saving budget budgeting ahorro ahorrar poupança economizar tabungan bachat risparmio risparmi risparmiare", listOf(c("Savings goal 80%", "target"), c("Budget on track", "badge-check"), c("Bill paid", "wallet"), c("Spent 20% less", "trending-up"))),
        Niche("Debt", "landmark", "debt loan loans credit mortgage bank deuda préstamo dívida hutang qarz debito debiti prestito mutuo", listOf(c("Debt paid off!", "badge-check"), c("Payment due", "calendar", "1"), c("Credit score 780", "trending-up"), c("Transfer received", "wallet"))),
        Niche("Real estate", "building-2", "apartment property rent mortgage", listOf(c("Offer accepted", "house"), c("Viewing booked", "calendar"), c("Rent received", "wallet", "1"), c("New lead", "users")), "real estate"),

        // ---------------------------------------------------------------- content and creativity
        Niche("Social media", "smartphone", "instagram tiktok followers algorithm", listOf(c("New follower", "users", "12"), c("Trending now", "flame"), c("99+ likes", "heart"), c("Your post is blowing up", "trending-up")), "social media"),
        Niche("Content", "camera", "content creator creators youtube youtuber reels vlog vlogging contenuti", listOf(c("New subscriber", "users", "24"), c("1,000 views", "trending-up"), c("New comment", "message-circle", "8"), c("Video uploaded", "badge-check"))),
        Niche("Viral", "flame", "viral trending", listOf(c("Trending now", "flame"), c("10K views", "trending-up"), c("99+ likes", "heart"), c("New follower", "users", "48"))),
        Niche("Podcast", "mic", "podcast podcasts episode interviewing", listOf(c("New episode live", "mic"), c("1,000 listens", "headphones"), c("Guest confirmed", "users"), c("Recording at 5pm", "calendar"))),
        Niche("Photography", "camera", "photo photos photography photographer camera picture pictures foto fotos fotografia", listOf(c("Photo saved", "camera"), c("Golden hour 6:40", "sun"), c("Edit exported", "badge-check"), c("2,400 likes", "heart"))),
        Niche("Art", "palette", "art artist drawing painting sketch illustration arte dibujo desenho disegno disegnare", listOf(c("Sketch saved", "pen-tool"), c("Commission request", "message-circle", "1"), c("Print sold", "shopping-bag"), c("New follower", "users", "6"))),
        Niche("Design", "pen-tool", "design designer figma logo branding diseño", listOf(c("Client approved", "badge-check"), c("New feedback", "message-circle", "2"), c("Logo v3 saved", "pen-tool"), c("Invoice paid", "wallet"))),
        Niche("Writing", "pen-tool", "writing writer novel author blog escribir escrever scrivere scrittura", listOf(c("Chapter done", "book-open"), c("2,000 words today", "flame"), c("Editor replied", "message-circle", "1"), c("Draft saved", "badge-check"))),
        Niche("Movies", "film", "movie movies film films series netflix cinema película filme", listOf(c("New episode out", "tv", "1"), c("Added to watchlist", "film"), c("Rated 9/10", "star"), c("Starts at 9pm", "clock"))),

        // ---------------------------------------------------------------- tech
        Niche("Tech", "cpu", "tech technology gadget gadgets tecnología tecnologia teknologi", listOf(c("Update available", "smartphone", "1"), c("Download complete", "badge-check"), c("Battery 100%", "zap"), c("New device connected", "laptop"))),
        Niche("AI", "bot", "ai chatgpt chatbot automation automate", listOf(c("Task automated", "zap"), c("Draft ready", "pen-tool"), c("3 hours saved", "timer"), c("New reply", "message-circle", "1")), "artificial intelligence"),
        Niche("Coding", "code", "coding code developer programming programmer software app apps programación programação programmazione", listOf(c("Build passed", "badge-check"), c("PR approved", "users", "1"), c("Bug fixed", "hammer"), c("Deployed", "rocket"))),
        Niche("Phone", "smartphone", "phone mobile iphone android smartphone celular móvil hp telefono cellulare", listOf(c("New message", "message-circle", "3"), c("Missed call", "smartphone", "1"), c("Low battery", "triangle-alert"), c("Screen time down 40%", "trending-up"))),
        Niche("Laptop", "laptop", "laptop computer pc macbook computadora computador", listOf(c("Update installed", "badge-check"), c("Battery 87%", "zap"), c("Backup complete", "shield"), c("File saved", "badge-check"))),
        Niche("Gaming", "gamepad-2", "gaming gamer gamers games videogames playstation xbox nintendo fortnite minecraft valorant roblox esports videogioco videogiochi giocare", listOf(c("Victory!", "trophy"), c("Level 50 reached", "star"), c("Friend invited you", "users", "1"), c("New high score", "medal"))),

        // ---------------------------------------------------------------- food
        Niche("Food", "utensils", "food khana restaurant restaurants comida makanan nourriture dinner lunch breakfast کھانا खाना cibo ristorante cena pranzo colazione", listOf(c("Order ready", "utensils", "1"), c("Table for 2 booked", "calendar"), c("5-star rating", "star"), c("Delivery in 10 min", "car"))),
        Niche("Cooking", "chef-hat", "cooking cook recipe recipes kitchen cocinar receta cozinhar receita masak resep cuisine cucina cucinare ricetta ricette", listOf(c("Timer done", "timer", "1"), c("Oven preheated", "flame"), c("Recipe saved", "book-open"), c("Dinner's ready", "soup"))),
        Niche("Baking", "cake", "baking bake cake cakes cookies bread dessert pastel bolo kue torta biscotti", listOf(c("Oven at 180°", "flame"), c("Timer done", "timer", "1"), c("Order for 2 cakes", "cake", "2"), c("Recipe saved", "book-open"))),
        Niche("Coffee", "coffee", "coffee chai tea café cafe kopi espresso latte caffè", listOf(c("Your latte is ready", "coffee", "1"), c("Free refill", "gift"), c("Order ready", "badge-check"), c("Stamp 9/10", "star"))),
        Niche("Pizza", "pizza", "pizza burger burgers fastfood", listOf(c("Order ready", "pizza", "1"), c("Out for delivery", "car"), c("Extra cheese added", "star"), c("Rated 5 stars", "star"))),
        Niche("Diet", "salad", "diet calories protein nutrition vegan keto fasting dieta nutrición calorie proteine", listOf(c("Calories 1,850", "flame"), c("Water goal hit", "droplets"), c("Meal logged", "apple"), c("Protein 140 g", "dumbbell"))),

        // ---------------------------------------------------------------- body and mind
        Niche("Gym", "dumbbell", "gym workout workouts fitness exercise training lifting gimnasio academia treino entrenamiento olahraga muscle palestra allenamento allenarsi muscoli", listOf(c("Workout done", "dumbbell"), c("7-day streak", "flame"), c("New record", "trophy"), c("Rest day tomorrow", "calendar"))),
        Niche("Running", "footprints", "running marathon jogging correr corrida lari corsa maratona", listOf(c("5 km done", "footprints"), c("New personal best", "medal"), c("Pace 5:12 /km", "timer"), c("10,000 steps", "trophy"))),
        Niche("Weight loss", "flame", "weight kilos kg pounds lbs fat peso berat dimagrire", listOf(c("-2 kg this month", "trending-up"), c("Workout done", "dumbbell"), c("Calories 1,850", "flame"), c("Goal 80% reached", "target")), "weight loss, lost weight"),
        Niche("Sleep", "moon", "sleep sleeping insomnia nap dormir sueño sono tidur neend sonno", listOf(c("Sleep score 92", "moon"), c("8h 10m slept", "bed"), c("Bedtime in 30 min", "clock"), c("Alarm 6:00", "bell"))),
        Niche("Health", "stethoscope", "health healthy doctor hospital sehat salud saúde kesehatan santé صحت dottore medico ospedale", listOf(c("Appointment confirmed", "calendar"), c("Heart rate 72", "heart"), c("Take your vitamins", "pill", "1"), c("Results ready", "badge-check"))),
        Niche("Mental health", "brain", "anxiety stress depression therapy therapist meditation mindfulness burnout ansia depressione", listOf(c("Breathe in, breathe out", "leaf"), c("Journal streak 14", "flame"), c("Screen time down 40%", "smartphone"), c("You're doing great", "smile")), "mental health"),
        Niche("Mindset", "brain", "mindset discipline motivation confidence habits habit overthinking disciplina motivazione abitudini", listOf(c("Day 30 of 30", "flame"), c("Habit done", "badge-check"), c("Goal reached", "target"), c("Keep going", "zap"))),
        Niche("Morning routine", "sun", "morning mornings sunrise", listOf(c("Alarm 5:30", "bell"), c("Water 500 ml", "droplets"), c("Workout done", "dumbbell"), c("Journal written", "pen-tool")), "morning routine"),
        Niche("Skincare", "sparkles", "skincare skin acne serum sunscreen spf glow moisturizer piel pele kulit pelle", listOf(c("Routine done", "sparkles"), c("SPF reminder", "sun", "1"), c("Glow-up day 30", "star"), c("Order shipped", "shopping-bag"))),
        Niche("Makeup", "sparkles", "makeup lipstick foundation maquillaje maquiagem", listOf(c("Look saved", "sparkles"), c("Back in stock", "shopping-bag", "1"), c("Tutorial posted", "camera"), c("New follower", "users", "9"))),
        Niche("Hair", "scissors", "hair haircut hairstyle barber salon cabello cabelo rambut baal capelli", listOf(c("Appointment booked", "calendar"), c("Fresh cut", "scissors"), c("Rated 5 stars", "star"), c("See you in 4 weeks", "clock"))),
        Niche("Fashion", "shirt", "fashion outfit outfits clothes wardrobe moda ropa roupa baju vestiti", listOf(c("Back in stock", "shirt", "1"), c("Outfit saved", "heart"), c("Sale 40% off", "shopping-cart"), c("Order shipped", "car"))),

        // ---------------------------------------------------------------- learning
        Niche("Study", "book-open", "study studying exam exams homework notes revision parhai padhai estudiar estudar belajar étudier studiare esame esami", listOf(c("Exam tomorrow", "calendar", "1"), c("Assignment due", "clock"), c("Study streak 30 days", "flame"), c("A+ result", "badge-check"))),
        Niche("School", "graduation-cap", "school college university degree students student campus escuela universidad escola faculdade sekolah kuliah scuola università", listOf(c("Acceptance letter", "badge-check"), c("Scholarship approved", "medal"), c("Class at 9am", "calendar"), c("Grades are out", "star", "1"))),
        Niche("Learning", "lightbulb", "learn learning learned course courses skill skills book books lesson imparare", listOf(c("Lesson complete", "badge-check"), c("New skill unlocked", "star"), c("Chapter 5 done", "book-open"), c("Certificate earned", "medal"))),
        Niche("Languages", "languages", "english spanish french arabic language languages vocabulary idioma língua bahasa inglese italiano", listOf(c("Lesson complete", "badge-check"), c("50-day streak", "flame"), c("20 new words", "book-open"), c("Level up", "trophy"))),
        Niche("Science", "flask-conical", "science experiment physics chemistry biology ciencia ciência scienza", listOf(c("Experiment done", "flask-conical"), c("Fun fact unlocked", "lightbulb"), c("Data saved", "badge-check"), c("Hypothesis confirmed", "star"))),
        Niche("History", "landmark", "history ancient empire historia história sejarah", listOf(c("On this day", "calendar"), c("Fun fact", "lightbulb"), c("Museum ticket", "landmark"), c("Map unlocked", "map"))),

        // ---------------------------------------------------------------- places
        Niche("Travel", "plane", "travel trip flight flights abroad vacation holiday holidays viaje viajar viagem liburan voyage safar سفر viaggio viaggi viaggiare volo vacanza vacanze", listOf(c("Boarding now", "plane"), c("Gate changed", "triangle-alert", "1"), c("Hotel confirmed", "house"), c("Trip in 3 days", "calendar"))),
        Niche("Beach", "waves", "beach ocean sea island surf playa praia pantai plage spiaggia", listOf(c("Sunny 31°", "sun"), c("Check-in open", "plane"), c("Sunset 6:42 pm", "sun"), c("Room with sea view", "house"))),
        Niche("Road trip", "car", "roadtrip", listOf(c("Trip 320 km", "map"), c("Fuel low", "triangle-alert", "1"), c("Next stop in 20 min", "map-pin"), c("Playlist? No, podcast", "headphones")), "road trip"),
        Niche("Camping", "tent", "camping camp hiking hike trail trek trekking", listOf(c("Campsite booked", "tent"), c("Trail 8 km", "map"), c("Sunset 6:42 pm", "sun"), c("No signal", "smartphone"))),
        Niche("Nature", "mountain", "nature mountain mountains outdoors forest summit montagna", listOf(c("Summit reached", "mountain"), c("Trail 12 km", "map"), c("Sunrise 5:58", "sun"), c("Altitude 3,200 m", "trending-up"))),
        Niche("City", "map-pin", "city downtown london paris dubai tokyo istanbul karachi lahore mumbai jakarta", listOf(c("You've arrived", "map-pin"), c("Train in 4 min", "train-front"), c("Table booked", "utensils"), c("Photo spot nearby", "camera"))),
        Niche("Car", "car", "car cars driving gaari gari coche carro mobil voiture macchina", listOf(c("Service due", "hammer", "1"), c("Fuel low", "triangle-alert"), c("Trip 320 km", "map"), c("Car washed", "droplets"))),

        // ---------------------------------------------------------------- home and people
        Niche("Home", "house", "home house ghar casa rumah maison گھر घर", listOf(c("Delivery at the door", "badge-check"), c("Lights off", "moon"), c("Bills paid", "wallet"), c("Guests arriving", "users", "3"))),
        Niche("DIY", "hammer", "diy renovation makeover furniture ikea paint painting", listOf(c("Project done", "badge-check"), c("Delivery tomorrow", "car"), c("Budget left $120", "wallet"), c("Before/after saved", "camera"))),
        Niche("Cleaning", "sparkles", "cleaning declutter organizing organize limpieza limpeza pulizia pulizie", listOf(c("Kitchen done", "badge-check"), c("Laundry finished", "droplets", "1"), c("Room 3 of 4", "house"), c("Sparkling", "sparkles"))),
        Niche("Plants", "sprout", "plant plants garden gardening flowers planta jardín jardim tanaman piante giardino", listOf(c("Time to water", "droplets", "1"), c("New leaf!", "leaf"), c("Bloom season", "flower-2"), c("Sunlight 6h", "sun"))),
        Niche("Pets", "paw-print", "dog dogs puppy cat cats kitten pet pets perro gato cachorro kucing anjing chien gatto gatti cagnolino", listOf(c("Walk time", "footprints", "1"), c("Vet booked", "stethoscope"), c("Treat unlocked", "gift"), c("New trick learned", "star"))),
        Niche("Parenting", "baby", "baby babies toddler parenting newborn mom dad bebé bebê bayi bambino bambini neonato", listOf(c("Nap time", "moon"), c("First steps!", "footprints"), c("School pickup 3pm", "clock", "1"), c("Milestone unlocked", "star"))),
        Niche("Family", "heart", "family parents kids children mother father ammi abbu bachay bachche familia família keluarga famille famiglia genitori figli", listOf(c("Family dinner 7pm", "utensils"), c("Mom is calling", "smartphone", "1"), c("Photo shared", "camera"), c("Love you", "heart"))),
        Niche("Friends", "users", "friends friend friendship amigos amigo teman dost yaar amici", listOf(c("Group chat", "message-circle", "27"), c("Plans for Friday", "calendar"), c("Photo shared", "camera"), c("On my way", "map-pin"))),
        Niche("Wedding", "gem", "wedding marriage engagement shaadi shadi boda casamento pernikahan matrimonio", listOf(c("Save the date", "calendar"), c("RSVP: 120 guests", "users"), c("Venue booked", "building-2"), c("Congratulations!", "gift"))),
        Niche("Charity", "hand-heart", "charity donate donation donations volunteer volunteering kindness", listOf(c("Donation received", "hand-heart"), c("Thank you!", "heart"), c("Goal 75% funded", "target"), c("40 volunteers", "users"))),

        // ---------------------------------------------------------------- sport
        Niche("Football", "trophy", "football soccer fútbol futebol sepakbola messi ronaldo calcio", listOf(c("Goal!", "trophy"), c("Kick-off 8pm", "clock"), c("Full time 2-1", "badge-check"), c("Player of the match", "medal"))),
        Niche("Cricket", "trophy", "cricket wicket wickets batting bowling ipl psl", listOf(c("SIX!", "flame"), c("Match starts 7pm", "clock"), c("Won by 5 wickets", "trophy"), c("Century!", "star"))),
        Niche("Basketball", "trophy", "basketball nba", listOf(c("Buzzer beater!", "flame"), c("Game day", "calendar"), c("Final 102-98", "badge-check"), c("MVP", "medal"))),
        Niche("Sports", "medal", "sport sports match tournament league athlete deportes esportes partita campionato", listOf(c("Match day", "calendar"), c("We won!", "trophy"), c("New personal best", "medal"), c("Training at 6am", "clock"))),
        Niche("Cycling", "bike", "cycling bike bicycle", listOf(c("Ride 42 km", "bike"), c("Climb done", "mountain"), c("Avg 28 km/h", "timer"), c("New personal best", "medal"))),

        // ---------------------------------------------------------------- feelings and ideas
        Niche("Idea", "lightbulb", "idea ideas khayal idée", listOf(c("Note saved", "pen-tool"), c("Reminder set", "bell"), c("Shared with team", "users"), c("Idea #42", "lightbulb"))),
        Niche("Goal", "target", "goal target maqsad meta objetivo tujuan objectif obiettivo obiettivi", listOf(c("Goal reached", "target"), c("7-day streak", "flame"), c("Milestone unlocked", "trophy"), c("Progress 80%", "trending-up"))),
        Niche("Success", "trophy", "success successful winning kamyabi éxito sucesso sukses succès", listOf(c("Goal reached", "target"), c("Milestone unlocked", "trophy"), c("Award won", "medal"), c("Congratulations!", "gift"))),
        Niche("Growth", "trending-up", "growth grow growing crecimiento crescimento crescita", listOf(c("Up 38% this month", "trending-up"), c("New follower", "users", "24"), c("Milestone unlocked", "trophy"), c("Best month ever", "star"))),
        Niche("Mistake", "triangle-alert", "mistake mistakes problem problems galti error errores erro warning errore errori sbaglio", listOf(c("Something went wrong", "triangle-alert", "1"), c("Missed deadline", "clock"), c("Low balance", "wallet"), c("Try again", "zap")), "big mistake, common mistake"),
        Niche("Secret", "lock", "secret secrets secreto segredo rahasia segreto segreti", listOf(c("Unlocked", "key"), c("Private note", "lock"), c("Only for you", "star"), c("Saved", "badge-check"))),
        Niche("Time", "clock", "waqt hours deadline routine schedule tiempo tempo waktu", listOf(c("Reminder", "bell", "1"), c("Meeting in 5 min", "clock"), c("Deadline today", "triangle-alert"), c("Task done", "badge-check")), "time management"),
        Niche("Productivity", "timer", "productivity productive focus procrastination", listOf(c("Focus 50 min", "timer"), c("Task done", "badge-check"), c("Inbox zero", "mail"), c("Deep work streak 5", "flame"))),
        Niche("Free", "gift", "bonus gift giveaway gratis grátis regalo", listOf(c("You won!", "gift", "1"), c("Code: FREE20", "key"), c("Claim now", "zap"), c("Sent to your inbox", "mail"))),
        Niche("Happy", "smile", "happy happiness grateful gratitude feliz bahagia khush felicità", listOf(c("Best day ever", "sun"), c("Gratitude list", "pen-tool"), c("Smiles: 100", "smile"), c("Love this", "heart"))),
        Niche("Energy", "zap", "energy tired exhausted energía energia", listOf(c("Energy 100%", "zap"), c("Coffee time", "coffee"), c("Power nap 20 min", "moon"), c("Back on track", "badge-check"))),
        Niche("Email", "mail", "email emails inbox newsletter", listOf(c("New email", "mail", "1"), c("Inbox zero", "badge-check"), c("Reply sent", "message-circle"), c("Newsletter out", "users"))),
        Niche("Water", "droplets", "water hydration hydrated agua água acqua", listOf(c("Water goal hit", "droplets"), c("Time to drink", "bell", "1"), c("Refill", "timer"), c("Feeling fresh", "smile"))),
        Niche("Medicine", "pill", "medicine vitamins supplements dawai medicina vitamine", listOf(c("Take your vitamins", "pill", "1"), c("Refill ready", "badge-check"), c("Reminder set", "bell"), c("Check-up booked", "calendar"))),
        Niche("Fruit", "apple", "fruit fruits vegetables fruta frutas buah frutta verdura", listOf(c("Fresh today", "leaf"), c("Snack time", "apple"), c("Added to cart", "shopping-cart", "3"), c("Healthy choice", "badge-check"))),
        Niche("Train", "train-front", "train trains subway metro tren trem kereta treno", listOf(c("Train in 4 min", "train-front"), c("Seat reserved", "badge-check"), c("Next stop", "map-pin"), c("Ticket saved", "smartphone"))),
        Niche("Safety", "shield", "password passwords privacy security scam scams hacked", listOf(c("New sign-in", "triangle-alert", "1"), c("Password changed", "key"), c("Account secured", "shield"), c("Code sent", "message-circle"))),
        Niche("News", "globe", "news headline headlines noticias notícias berita notizie", listOf(c("Breaking news", "zap", "1"), c("Just in", "bell"), c("Trending now", "flame"), c("Read later", "book-open"))),
        Niche("Love", "heart", "love relationship relationships amor cinta mohabbat amore", listOf(c("New message", "message-circle", "1"), c("Good morning", "sun"), c("Dinner at 8", "utensils"), c("Thinking of you", "heart"))),
        Niche("Fear", "triangle-alert", "fear afraid scared scary miedo medo takut paura", listOf(c("Deep breath", "leaf"), c("You've got this", "zap"), c("Do it scared", "flame"), c("First step done", "footprints"))),
        Niche("Weekend", "calendar", "weekend saturday sunday", listOf(c("Plans for Saturday", "calendar"), c("Out of office", "mail"), c("Sleep in", "moon"), c("Friends are in", "users", "3"))),
        Niche("Weather", "sun", "weather summer winter rain sunny verano invierno inverno pioggia", listOf(c("Sunny 31°", "sun"), c("Rain at 4pm", "droplets", "1"), c("Feels like 35°", "flame"), c("Clear tonight", "moon"))),
    )

    /**
     * Words that say more than their topic does, shown as they were said: "Pizza" and "Dubai", not "Pizza"
     * for a burger or "City". Given in the way they're written.
     */
    private val SHOWN: Map<String, String> = (
        "Pizza Burger Burgers Coffee Tea Chai Espresso Latte Breakfast Lunch Dinner Restaurant Recipe Kitchen Bread Cookies Cake Protein Calories Vegan Keto Fasting " +
            "Instagram TikTok YouTube Netflix Amazon ChatGPT Figma Minecraft Fortnite Roblox Valorant PlayStation Xbox Nintendo iPhone Android MacBook Laptop Camera Podcast " +
            "Bitcoin Ethereum Stocks Dividends Mortgage Loan Rent Salary Interview Promotion Boss Meeting Meetings Clients Customers Followers Algorithm Logo Novel Drawing Painting " +
            "Workout Marathon Muscle Doctor Hospital Therapy Anxiety Stress Burnout Meditation Discipline Motivation Confidence Habits Overthinking Sunscreen Acne Serum Haircut Barber Outfit Outfits Wardrobe Lipstick " +
            "Exam Exams Homework College University Degree Book Books English Spanish French Arabic Physics Chemistry Biology " +
            "London Paris Dubai Tokyo Istanbul Karachi Lahore Mumbai Jakarta Flight Flights Vacation Beach Ocean Island Hiking Forest Mountain Mountains " +
            "Furniture Garden Flowers Dog Dogs Puppy Cat Cats Kitten Baby Mom Dad Kids Marriage Wedding Football Soccer Cricket Basketball Messi Ronaldo Bicycle Giveaway Summer Winter Rain " +
            "Email Inbox Water Medicine Vitamins Fruit Vegetables Train Subway Password Scam News Love Fear Weekend"
        ).split(' ').associateBy { it.lowercase() }

    private val byLabel: Map<String, Niche> = NICHES.associateBy { it.label }

    /** Related notifications for a topic; empty when there are none, so Burst falls back to the single pill. */
    fun related(label: String): List<Chip> = topicOf(label)?.chips ?: emptyList()

    /** The topic behind a label: its own name, or a word that belongs to it ("Dubai" is a City). */
    private fun topicOf(label: String): Niche? = byLabel[label] ?: phrases[label.lowercase()] ?: singles[clean(label)]

    /** Notifications saved in a graphic's prefix, one per line as "text|icon|badge" (older projects have these). */
    fun notes(prefix: String): List<Chip> = prefix.lines().mapNotNull { l ->
        val p = l.split('|')
        val text = p.getOrNull(0)?.trim().orEmpty()
        if (text.isEmpty()) null else Chip(text, p.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "lightbulb", p.getOrNull(2)?.takeIf { it.isNotBlank() })
    }

    /** Every label and icon, for pickers. */
    val labels: List<String> get() = NICHES.map { it.label }

    /** Two-word phrases win over single words ("business idea" beats "business"). Earlier niches win ties. */
    private val phrases: Map<String, Niche> = buildMap {
        NICHES.forEach { n -> n.phrases.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { putIfAbsent(it, n) } }
    }

    private val singles: Map<String, Niche> = buildMap {
        NICHES.forEach { n -> n.words.split(' ').filter { it.isNotBlank() }.forEach { putIfAbsent(clean(it), n) } }
    }

    /** Topic designs that bring related notes along with the topic (see GraphicType.TOPIC designs). */
    const val BURST = 1
    const val STACK = 6
    fun isCluster(design: Int) = design == BURST || design == STACK

    /**
     * One family of topic pop-ups per video (single design to cluster design), so a reel looks consistent
     * while reels look different from each other: glass, white cards, tags, icon pops, stickers.
     */
    private val FAMILIES = listOf(0 to BURST, 5 to STACK, 4 to STACK, 2 to BURST, 3 to STACK, 5 to BURST)
    fun family(seed: String): Pair<Int, Int> = FAMILIES[kotlin.math.abs(seed.hashCode() % FAMILIES.size)]
    fun singleDesign(seed: String) = family(seed).first

    private const val SHOW_MS = 2000L
    /** The Burst cluster needs longer for its notifications to arrive one by one. */
    private const val BURST_MS = 2800L
    private const val SPACING_MS = 4200L
    /** Room kept clear around other graphics so pop-ups never collide with charts or counters. */
    private const val CLEAR_MS = 1800L

    private fun clean(w: String) = w.lowercase().trim { !it.isLetterOrDigit() }

    fun detect(words: List<Word>, taken: List<Graphic> = emptyList(), max: Int = 8): List<Graphic> {
        if (words.isEmpty()) return emptyList()
        val out = mutableListOf<Graphic>()
        val usedLabels = taken.filter { it.type == GraphicType.TOPIC || it.isScene }.mapNotNull { topicOf(it.label)?.label }.toMutableSet()
        val (single, cluster) = family(words.take(40).joinToString(" ") { it.text })
        fun free(at: Long) =
            taken.none { at in (it.atMs - CLEAR_MS) until (it.atMs + it.durationMs + 200) } &&
                out.none { kotlin.math.abs(it.atMs - at) < SPACING_MS }
        var i = 0
        while (i < words.size && out.size < max) {
            val w = clean(words[i].text)
            val pair = if (i + 1 < words.size) "$w ${clean(words[i + 1].text)}" else ""
            val hit = phrases[pair]?.let { it to 2 } ?: singles[w]?.let { it to 1 }
            if (hit != null) {
                val (niche, len) = hit
                // "a trip to Dubai": the thing itself is right behind, and says more than "Travel".
                if (len == 1 && w !in SHOWN && (i + 1..minOf(i + 4, words.lastIndex)).any { clean(words[it].text) in SHOWN && singles[clean(words[it].text)]?.label !in usedLabels }) { i++; continue }
                val at = (words[i].startMs - 80).coerceAtLeast(0)
                // Each topic once per video keeps it from feeling spammy.
                if (niche.label !in usedLabels && free(at)) {
                    // The first topic brings its related notes along; the rest are calm single pop-ups.
                    val burst = out.none { isCluster(it.design) } && niche.chips.size >= 3
                    out += Graphic(
                        id = UUID.randomUUID().toString().take(10),
                        type = GraphicType.TOPIC,
                        atMs = at,
                        durationMs = if (burst) BURST_MS else SHOW_MS,
                        label = if (len == 1) SHOWN[w] ?: niche.label else niche.label,
                        suffix = niche.icon,
                        design = if (burst) cluster else single,
                    )
                    usedLabels += niche.label
                }
                i += len
            } else i++
        }
        return out
    }

    /** Whether [label] is a thing you can picture ("Coffee", "Dubai"), rather than a broad subject ("Time"). */
    fun concrete(label: String): Boolean = SHOWN.values.contains(label) || phrases.values.any { it.label == label && it.words.isEmpty() }

    /** The subject [label] belongs to: "City" for "Dubai". */
    fun subject(label: String): String? = topicOf(label)?.label

    /** Label and icon for a word or phrase someone types in, if we know it. */
    fun lookup(text: String): Pair<String, String>? {
        val t = text.trim().lowercase()
        (phrases[t] ?: byLabel.values.firstOrNull { it.label.lowercase() == t })?.let { return it.label to it.icon }
        val ws = t.split(Regex("\\s+")).map { clean(it) }
        ws.zipWithNext { a, b -> phrases["$a $b"] }.firstOrNull { it != null }?.let { return it.label to it.icon }
        ws.forEach { w -> singles[w]?.let { return it.label to it.icon } }
        return null
    }
}
