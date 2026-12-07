package com.example.data.ai

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class OfflineCity(
    val name: String,
    val country: String,
    val lat: Double,
    val lon: Double
)

object OfflinePlaceResolver {

    private val CITIES = listOf(
        // India
        OfflineCity("Mumbai", "India", 19.076, 72.8777),
        OfflineCity("Delhi", "India", 28.6139, 77.209),
        OfflineCity("Bengaluru", "India", 12.9716, 77.5946),
        OfflineCity("Hyderabad", "India", 17.385, 78.4867),
        OfflineCity("Chennai", "India", 13.0827, 80.2707),
        OfflineCity("Kolkata", "India", 22.5726, 88.3639),
        OfflineCity("Pune", "India", 18.5204, 73.8567),
        OfflineCity("Ahmedabad", "India", 23.0225, 72.5714),
        OfflineCity("Jaipur", "India", 26.9124, 75.7873),
        OfflineCity("Udaipur", "India", 24.5854, 73.7125),
        OfflineCity("Jodhpur", "India", 26.2389, 73.0243),
        OfflineCity("Jaisalmer", "India", 26.9157, 70.9083),
        OfflineCity("Goa", "India", 15.2993, 74.124),
        OfflineCity("Panaji", "India", 15.4909, 73.8278),
        OfflineCity("Manali", "India", 32.2432, 77.1892),
        OfflineCity("Shimla", "India", 31.1048, 77.1734),
        OfflineCity("Kasol", "India", 32.01, 77.315),
        OfflineCity("Dharamshala", "India", 32.219, 76.3234),
        OfflineCity("Leh", "India", 34.1526, 77.5771),
        OfflineCity("Srinagar", "India", 34.0837, 74.7973),
        OfflineCity("Gulmarg", "India", 34.0484, 74.3805),
        OfflineCity("Rishikesh", "India", 30.0869, 78.2676),
        OfflineCity("Dehradun", "India", 30.3165, 78.0322),
        OfflineCity("Mussoorie", "India", 30.4598, 78.0644),
        OfflineCity("Nainital", "India", 29.3919, 79.4542),
        OfflineCity("Agra", "India", 27.1767, 78.0081),
        OfflineCity("Varanasi", "India", 25.3176, 82.9739),
        OfflineCity("Lucknow", "India", 26.8467, 80.9462),
        OfflineCity("Chandigarh", "India", 30.7333, 76.7794),
        OfflineCity("Amritsar", "India", 31.634, 74.8723),
        OfflineCity("Kochi", "India", 9.9312, 76.2673),
        OfflineCity("Munnar", "India", 10.0889, 77.0595),
        OfflineCity("Alleppey", "India", 9.4981, 76.3388),
        OfflineCity("Ooty", "India", 11.4102, 76.695),
        OfflineCity("Coorg", "India", 12.3375, 75.8069),
        OfflineCity("Mysuru", "India", 12.2958, 76.6394),
        OfflineCity("Pondicherry", "India", 11.9416, 79.8083),
        OfflineCity("Hampi", "India", 15.335, 76.46),
        OfflineCity("Gokarna", "India", 14.5479, 74.3188),
        OfflineCity("Darjeeling", "India", 27.041, 88.2663),
        OfflineCity("Gangtok", "India", 27.3389, 88.6065),
        OfflineCity("Shillong", "India", 25.5788, 91.8933),
        OfflineCity("Guwahati", "India", 26.1445, 91.7362),
        OfflineCity("Lonavala", "India", 18.7557, 73.4091),
        OfflineCity("Mahabaleshwar", "India", 17.9307, 73.6477),
        OfflineCity("Alibaug", "India", 18.6414, 72.8722),
        OfflineCity("Surat", "India", 21.1702, 72.8311),
        OfflineCity("Vadodara", "India", 22.3072, 73.1812),
        OfflineCity("Indore", "India", 22.7196, 75.8577),
        OfflineCity("Bhopal", "India", 23.2599, 77.4126),
        OfflineCity("Nagpur", "India", 21.1458, 79.0882),
        OfflineCity("Visakhapatnam", "India", 17.6868, 83.2185),
        OfflineCity("Thiruvananthapuram", "India", 8.5241, 76.9366),
        OfflineCity("Coimbatore", "India", 11.0168, 76.9558),
        OfflineCity("Port Blair", "India", 11.6234, 92.7265),
        // Global
        OfflineCity("Dubai", "UAE", 25.2048, 55.2708),
        OfflineCity("Abu Dhabi", "UAE", 24.4539, 54.3773),
        OfflineCity("Singapore", "Singapore", 1.3521, 103.8198),
        OfflineCity("Bangkok", "Thailand", 13.7563, 100.5018),
        OfflineCity("Phuket", "Thailand", 7.8804, 98.3923),
        OfflineCity("Bali", "Indonesia", -8.3405, 115.092),
        OfflineCity("Kuala Lumpur", "Malaysia", 3.139, 101.6869),
        OfflineCity("Tokyo", "Japan", 35.6762, 139.6503),
        OfflineCity("Kyoto", "Japan", 35.0116, 135.7681),
        OfflineCity("Osaka", "Japan", 34.6937, 135.5023),
        OfflineCity("Seoul", "South Korea", 37.5665, 126.978),
        OfflineCity("Hong Kong", "China", 22.3193, 114.1694),
        OfflineCity("London", "UK", 51.5074, -0.1278),
        OfflineCity("Paris", "France", 48.8566, 2.3522),
        OfflineCity("Nice", "France", 43.7102, 7.262),
        OfflineCity("Amsterdam", "Netherlands", 52.3676, 4.9041),
        OfflineCity("Berlin", "Germany", 52.52, 13.405),
        OfflineCity("Munich", "Germany", 48.1351, 11.582),
        OfflineCity("Zurich", "Switzerland", 47.3769, 8.5417),
        OfflineCity("Interlaken", "Switzerland", 46.6863, 7.8632),
        OfflineCity("Zermatt", "Switzerland", 46.0207, 7.7491),
        OfflineCity("Rome", "Italy", 41.9028, 12.4964),
        OfflineCity("Milan", "Italy", 45.4642, 9.19),
        OfflineCity("Venice", "Italy", 45.4408, 12.3155),
        OfflineCity("Barcelona", "Spain", 41.3874, 2.1686),
        OfflineCity("Madrid", "Spain", 40.4168, -3.7038),
        OfflineCity("Lisbon", "Portugal", 38.7223, -9.1393),
        OfflineCity("Istanbul", "Turkey", 41.0082, 28.9784),
        OfflineCity("Cairo", "Egypt", 30.0444, 31.2357),
        OfflineCity("Reykjavik", "Iceland", 64.1466, -21.9426),
        OfflineCity("New York", "USA", 40.7128, -74.006),
        OfflineCity("San Francisco", "USA", 37.7749, -122.4194),
        OfflineCity("Los Angeles", "USA", 34.0522, -118.2437),
        OfflineCity("Las Vegas", "USA", 36.1699, -115.1398),
        OfflineCity("Seattle", "USA", 47.6062, -122.3321),
        OfflineCity("Chicago", "USA", 41.8781, -87.6298),
        OfflineCity("Miami", "USA", 25.7617, -80.1918),
        OfflineCity("Toronto", "Canada", 43.6532, -79.3832),
        OfflineCity("Vancouver", "Canada", 49.2827, -123.1207),
        OfflineCity("Banff", "Canada", 51.1784, -115.5708),
        OfflineCity("Sydney", "Australia", -33.8688, 151.2093),
        OfflineCity("Melbourne", "Australia", -37.8136, 144.9631),
        OfflineCity("Queenstown", "New Zealand", -45.0312, 168.6626),
        OfflineCity("Male", "Maldives", 4.1755, 73.5093),
        OfflineCity("Doha", "Qatar", 25.2854, 51.531),
        OfflineCity("Kathmandu", "Nepal", 27.7172, 85.324),
        OfflineCity("Pokhara", "Nepal", 28.2096, 83.9856),
        OfflineCity("Colombo", "Sri Lanka", 6.9271, 79.8612)
    )

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return r * 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
    }

    fun resolveOfflinePlaceName(lat: Double?, lon: Double?): String {
        if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite()) return ""
        if (kotlin.math.abs(lat) > 90.0 || kotlin.math.abs(lon) > 180.0 || (lat == 0.0 && lon == 0.0)) {
            return ""
        }
        var best: OfflineCity? = null
        var bestDist = Double.MAX_VALUE
        for (city in CITIES) {
            val d = haversineKm(lat, lon, city.lat, city.lon)
            if (d < bestDist) {
                bestDist = d
                best = city
            }
        }
        if (best != null && bestDist <= 75.0) {
            return "${best.name}, ${best.country}"
        }
        return String.format(java.util.Locale.US, "%.2f°, %.2f°", lat, lon)
    }
}
