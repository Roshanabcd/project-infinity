package com.example.game.npc

import com.example.game.math.Vec3
import com.example.game.player.BodyPreset
import com.example.game.world.DistrictId

/**
 * Phase 3.3.1 Offline NPC Identity Catalog:
 * - 16 handcrafted persistent important residents (2 per district across all 8 districts)
 * - Disjoint Male & Female first-name pools + surname pool (>6,000 unique ambient names)
 * - District-appropriate occupations and contextual background lines across all 8 districts & 10 archetypes
 * - 100% original fictional characters; zero third-party or copyrighted IP
 */
object NpcIdentityCatalog {

    /**
     * 16 persistent recurring local characters anchored across all 8 districts of Infinity Bay.
     * Their names, occupations, backgrounds, visual presets, and traits persist across sessions.
     */
    val importantResidents: List<NpcIdentityProfile> = listOf(
        // 1–2: Sunset District
        NpcIdentityProfile(
            identityId = "imp_sunset_maya_solis",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Maya Solis",
            occupation = "Sunset Avenue Roaster",
            backgroundSummary = "Runs the corner espresso counter near Infinity Plaza and knows every regular on Sunset Boulevard.",
            homeDistrict = DistrictId.SUNSET_DISTRICT,
            archetype = NpcArchetype.SHOP_WORKER,
            bodyPreset = BodyPreset.FEMALE,
            personality = NpcPersonalityTraits(friendliness = 0.90f, confidence = 0.72f, patience = 0.84f, aggression = 0.12f),
            preferredPresetId = "shop_f_apron",
            anchorPosition = Vec3(14f, 0f, 18f),
            generationSeed = 10001
        ),
        NpcIdentityProfile(
            identityId = "imp_sunset_devon_mercer",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Devon Mercer",
            occupation = "Apex Auto Lead Tuner",
            backgroundSummary = "Specializes in coastal suspension setups at Sunset Garage and speaks quickly between test runs.",
            homeDistrict = DistrictId.SUNSET_DISTRICT,
            archetype = NpcArchetype.CONSTRUCTION_WORKER,
            bodyPreset = BodyPreset.MALE,
            personality = NpcPersonalityTraits(friendliness = 0.52f, confidence = 0.86f, patience = 0.34f, aggression = 0.44f),
            preferredPresetId = "const_m_denim",
            anchorPosition = Vec3(-28f, 0f, -22f),
            generationSeed = 10002
        ),

        // 3–4: Downtown Financial
        NpcIdentityProfile(
            identityId = "imp_downtown_julian_vance",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Julian Vance",
            occupation = "Skyline Asset Director",
            backgroundSummary = "Manages maritime trade portfolios from the central financial tower and keeps a razor-tight schedule.",
            homeDistrict = DistrictId.DOWNTOWN_FINANCIAL,
            archetype = NpcArchetype.BUSINESS_PROFESSIONAL,
            bodyPreset = BodyPreset.MALE,
            personality = NpcPersonalityTraits(friendliness = 0.32f, confidence = 0.92f, patience = 0.24f, aggression = 0.68f),
            preferredPresetId = "exec_m_navy",
            anchorPosition = Vec3(115f, 0f, -15f),
            generationSeed = 10003
        ),
        NpcIdentityProfile(
            identityId = "imp_downtown_priya_subramanian",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Priya Subramanian",
            occupation = "Metro Urban Architect",
            backgroundSummary = "Helped design Infinity Bay's pedestrian skywalks and sketches skyline facades during lunch.",
            homeDistrict = DistrictId.DOWNTOWN_FINANCIAL,
            archetype = NpcArchetype.OFFICE_WORKER,
            bodyPreset = BodyPreset.FEMALE,
            personality = NpcPersonalityTraits(friendliness = 0.80f, confidence = 0.76f, patience = 0.78f, aggression = 0.16f),
            preferredPresetId = "office_f_cream",
            anchorPosition = Vec3(145f, 0f, 22f),
            generationSeed = 10004
        ),

        // 5–6: Residential Neighborhood
        NpcIdentityProfile(
            identityId = "imp_residential_clara_lindholm",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Clara Lindholm",
            occupation = "Oakridge Branch Librarian",
            backgroundSummary = "Curates local bay history archives and walks the tree-lined residential blocks every afternoon.",
            homeDistrict = DistrictId.RESIDENTIAL_NEIGHBORHOOD,
            archetype = NpcArchetype.CASUAL_PEDESTRIAN,
            bodyPreset = BodyPreset.FEMALE,
            personality = NpcPersonalityTraits(friendliness = 0.88f, confidence = 0.58f, patience = 0.92f, aggression = 0.10f),
            preferredPresetId = "cas_f_mint",
            anchorPosition = Vec3(-125f, 0f, 115f),
            generationSeed = 10005
        ),
        NpcIdentityProfile(
            identityId = "imp_residential_hector_alvarez",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Hector Alvarez",
            occupation = "Neighborhood Watch Organizer",
            backgroundSummary = "Retired civil inspector who keeps tabs on sidewalk lighting and quiet residential intersections.",
            homeDistrict = DistrictId.RESIDENTIAL_NEIGHBORHOOD,
            archetype = NpcArchetype.SECURITY_PERSONNEL,
            bodyPreset = BodyPreset.MALE,
            personality = NpcPersonalityTraits(friendliness = 0.46f, confidence = 0.82f, patience = 0.44f, aggression = 0.62f),
            preferredPresetId = "sec_m_civic",
            anchorPosition = Vec3(-105f, 0f, 145f),
            generationSeed = 10006
        ),

        // 7–8: Industrial District
        NpcIdentityProfile(
            identityId = "imp_industrial_sergei_volkov",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Sergei Volkov",
            occupation = "Harbor Freight Foreman",
            backgroundSummary = "Oversees crane shifts along the southern container docks and has little patience for idle chatter.",
            homeDistrict = DistrictId.INDUSTRIAL_DISTRICT,
            archetype = NpcArchetype.INDUSTRIAL_WORKER,
            bodyPreset = BodyPreset.MALE,
            personality = NpcPersonalityTraits(friendliness = 0.26f, confidence = 0.88f, patience = 0.28f, aggression = 0.78f),
            preferredPresetId = "ind_m_slate",
            anchorPosition = Vec3(140f, 0f, 150f),
            generationSeed = 10007
        ),
        NpcIdentityProfile(
            identityId = "imp_industrial_keiko_tanaka",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Keiko Tanaka",
            occupation = "Port Logistics Engineer",
            backgroundSummary = "Optimizes cargo routes between the industrial yard and the transit highway interchange.",
            homeDistrict = DistrictId.INDUSTRIAL_DISTRICT,
            archetype = NpcArchetype.CONSTRUCTION_WORKER,
            bodyPreset = BodyPreset.FEMALE,
            personality = NpcPersonalityTraits(friendliness = 0.64f, confidence = 0.78f, patience = 0.74f, aggression = 0.24f),
            preferredPresetId = "const_f_hi_vis",
            anchorPosition = Vec3(115f, 0f, 175f),
            generationSeed = 10008
        ),

        // 9–10: Coastal Waterfront
        NpcIdentityProfile(
            identityId = "imp_coastal_mateo_delgado",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Mateo Delgado",
            occupation = "Golden Sands Surf Instructor",
            backgroundSummary = "Teaches sunrise paddleboarding along the bay and always greets passersby on the boardwalk.",
            homeDistrict = DistrictId.COASTAL_WATERFRONT,
            archetype = NpcArchetype.ATHLETE,
            bodyPreset = BodyPreset.MALE,
            personality = NpcPersonalityTraits(friendliness = 0.92f, confidence = 0.80f, patience = 0.86f, aggression = 0.14f),
            preferredPresetId = "ath_m_cobalt",
            anchorPosition = Vec3(-155f, 0f, -120f),
            generationSeed = 10009
        ),
        NpcIdentityProfile(
            identityId = "imp_coastal_nadia_osei",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Nadia Osei",
            occupation = "Bay Marine Biologist",
            backgroundSummary = "Tracks tidal currents near the marina pier and shares wildlife notes with curious visitors.",
            homeDistrict = DistrictId.COASTAL_WATERFRONT,
            archetype = NpcArchetype.TOURIST,
            bodyPreset = BodyPreset.FEMALE,
            personality = NpcPersonalityTraits(friendliness = 0.78f, confidence = 0.70f, patience = 0.80f, aggression = 0.18f),
            preferredPresetId = "tour_f_coral",
            anchorPosition = Vec3(-130f, 0f, -155f),
            generationSeed = 10010
        ),

        // 11–12: Government Civic
        NpcIdentityProfile(
            identityId = "imp_civic_simone_adeyemi",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Dr. Simone Adeyemi",
            occupation = "Infinity General Triage Lead",
            backgroundSummary = "Coordinates emergency readiness at Infinity General Hospital and stays remarkably calm under pressure.",
            homeDistrict = DistrictId.GOVERNMENT_CIVIC,
            archetype = NpcArchetype.MEDICAL_PERSONNEL,
            bodyPreset = BodyPreset.FEMALE,
            personality = NpcPersonalityTraits(friendliness = 0.82f, confidence = 0.90f, patience = 0.84f, aggression = 0.15f),
            preferredPresetId = "med_f_scrubs",
            anchorPosition = Vec3(18f, 0f, -135f),
            generationSeed = 10011
        ),
        NpcIdentityProfile(
            identityId = "imp_civic_marcus_thorne",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Marcus Thorne",
            occupation = "Civic Plaza Security Chief",
            backgroundSummary = "Supervises civic square foot patrols and keeps a vigilant eye on crosswalk traffic near City Hall.",
            homeDistrict = DistrictId.GOVERNMENT_CIVIC,
            archetype = NpcArchetype.SECURITY_PERSONNEL,
            bodyPreset = BodyPreset.MALE,
            personality = NpcPersonalityTraits(friendliness = 0.38f, confidence = 0.91f, patience = 0.56f, aggression = 0.60f),
            preferredPresetId = "sec_m_civic",
            anchorPosition = Vec3(-18f, 0f, -155f),
            generationSeed = 10012
        ),

        // 13–14: Transportation Hub
        NpcIdentityProfile(
            identityId = "imp_transit_tessa_callahan",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Tessa Callahan",
            occupation = "Central Rail Dispatcher",
            backgroundSummary = "Keeps regional express timetables synchronized at the Transit Hub and moves with crisp efficiency.",
            homeDistrict = DistrictId.TRANSPORTATION_HUB,
            archetype = NpcArchetype.OFFICE_WORKER,
            bodyPreset = BodyPreset.FEMALE,
            personality = NpcPersonalityTraits(friendliness = 0.50f, confidence = 0.84f, patience = 0.30f, aggression = 0.48f),
            preferredPresetId = "office_f_sky",
            anchorPosition = Vec3(145f, 0f, -135f),
            generationSeed = 10013
        ),
        NpcIdentityProfile(
            identityId = "imp_transit_omar_haddad",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Omar Haddad",
            occupation = "Interchange Transit Inspector",
            backgroundSummary = "Guides travelers across bus concourses and overpass ramps with detailed knowledge of every district.",
            homeDistrict = DistrictId.TRANSPORTATION_HUB,
            archetype = NpcArchetype.SECURITY_PERSONNEL,
            bodyPreset = BodyPreset.MALE,
            personality = NpcPersonalityTraits(friendliness = 0.76f, confidence = 0.74f, patience = 0.78f, aggression = 0.22f),
            preferredPresetId = "office_m_sage",
            anchorPosition = Vec3(120f, 0f, -110f),
            generationSeed = 10014
        ),

        // 15–16: Countryside Hills
        NpcIdentityProfile(
            identityId = "imp_countryside_rowan_gallagher",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Rowan Gallagher",
            occupation = "Pinecrest Trail Warden",
            backgroundSummary = "Maintains the ridge footpaths above Infinity Bay and welcomes hikers exploring the northern hills.",
            homeDistrict = DistrictId.COUNTRYSIDE_HILLS,
            archetype = NpcArchetype.ATHLETE,
            bodyPreset = BodyPreset.MALE,
            personality = NpcPersonalityTraits(friendliness = 0.84f, confidence = 0.78f, patience = 0.88f, aggression = 0.18f),
            preferredPresetId = "cas_m_mustard",
            anchorPosition = Vec3(-155f, 0f, 155f),
            generationSeed = 10015
        ),
        NpcIdentityProfile(
            identityId = "imp_countryside_freya_lindqvist",
            tier = NpcIdentityTier.PERSISTENT_IMPORTANT,
            fullName = "Freya Lindqvist",
            occupation = "Hilltop Botanical Illustrator",
            backgroundSummary = "Paints coastal pine flora along the ridge overlooks and prefers peaceful trails over busy avenues.",
            homeDistrict = DistrictId.COUNTRYSIDE_HILLS,
            archetype = NpcArchetype.TOURIST,
            bodyPreset = BodyPreset.FEMALE,
            personality = NpcPersonalityTraits(friendliness = 0.66f, confidence = 0.36f, patience = 0.90f, aggression = 0.08f),
            preferredPresetId = "tour_f_sun",
            anchorPosition = Vec3(-185f, 0f, 130f),
            generationSeed = 10016
        )
    )

    val importantById: Map<String, NpcIdentityProfile> = importantResidents.associateBy { it.identityId }
    val importantByDistrict: Map<DistrictId, List<NpcIdentityProfile>> = importantResidents.groupBy { it.homeDistrict }
    val reservedImportantNames: Set<String> = importantResidents.map { it.fullName }.toSet()

    // 48 Male first names (disjoint from important residents' exact full names)
    val maleFirstNames: List<String> = listOf(
        "Adrian", "Alec", "Anton", "Arthur", "Benji", "Brandon", "Caleb", "Cedric",
        "Colin", "Damian", "Dante", "Darius", "Declan", "Elias", "Emil", "Evan",
        "Felix", "Gabe", "Gavin", "Graham", "Grant", "Hugo", "Ian", "Isaac",
        "Jalen", "Javier", "Jonas", "Kieran", "Landon", "Leo", "Lorenzo", "Malcolm",
        "Martin", "Micah", "Miles", "Nathan", "Nikolai", "Nolan", "Oscar", "Rafael",
        "Reuben", "Rory", "Samir", "Soren", "Tariq", "Tobias", "Wesley", "Xavier"
    )

    // 48 Female first names
    val femaleFirstNames: List<String> = listOf(
        "Aaliyah", "Adele", "Alina", "Anika", "Aria", "Astrid", "Beatrice", "Bianca",
        "Camila", "Celine", "Corinne", "Dahlia", "Daphne", "Eleanor", "Elise", "Esme",
        "Farah", "Fiona", "Gemma", "Giselle", "Helena", "Imani", "Ines", "Iris",
        "Jada", "Jocelyn", "Katarina", "Kendra", "Leila", "Lina", "Lucia", "Maren",
        "Marisol", "Miriam", "Naomi", "Noelle", "Paloma", "Renee", "Sabrina", "Selena",
        "Sienna", "Sonia", "Talia", "Valerie", "Vera", "Yara", "Zara", "Zuri"
    )

    // 64 Surnames (48 * 64 = 3,072 unique combinations per gender -> 6,144 total)
    val surnames: List<String> = listOf(
        "Abbasi", "Ackerman", "Adebayo", "Aguilar", "Akiyama", "Andersen", "Arroyo", "Bauer",
        "Beaumont", "Bhatia", "Bianchi", "Brennan", "Caldwell", "Camacho", "Castillo", "Chambers",
        "Choudhury", "Cortez", "Dalton", "Dawson", "Delacroix", "Desai", "Donovan", "Duarte",
        "Eisenberg", "Espinoza", "Farrell", "Fernandez", "Fischer", "Fontaine", "Fujimoto", "Garrison",
        "Gomez", "Graves", "Halvorsen", "Harlow", "Hayashi", "Herrera", "Holbrook", "Ibrahim",
        "Jansen", "Kaminski", "Kapoor", "Keller", "Kessler", "Kimura", "Korsakov", "Larson",
        "Lawson", "Macedo", "Maldonado", "Marchetti", "Mendoza", "Morita", "Nakashima", "Navarro",
        "Ndiaye", "O'Connor", "Okafor", "Ortega", "Pellegrini", "Reyes", "Sandoval", "Vargas"
    )

    /**
     * District-appropriate occupation pool keyed by (DistrictId, NpcArchetype) with clean fallback.
     */
    fun occupationsFor(district: DistrictId, archetype: NpcArchetype): List<String> {
        val specific = when (district) {
            DistrictId.DOWNTOWN_FINANCIAL -> when (archetype) {
                NpcArchetype.BUSINESS_PROFESSIONAL -> listOf("Investment Strategist", "Corporate Counsel", "Venture Partner", "Maritime Fund Manager")
                NpcArchetype.OFFICE_WORKER -> listOf("Equity Risk Analyst", "Financial Auditor", "Compliance Specialist", "Operations Coordinator")
                NpcArchetype.SHOP_WORKER -> listOf("Espresso Barista", "Tailoring Specialist", "Lobby Concierge")
                NpcArchetype.SECURITY_PERSONNEL -> listOf("Tower Security Officer", "Executive Lobby Guard")
                else -> listOf("Downtown Commuter", "City Courier", "Freelance Consultant")
            }
            DistrictId.SUNSET_DISTRICT -> when (archetype) {
                NpcArchetype.SHOP_WORKER -> listOf("Boutique Manager", "Artisan Baker", "Vinyl Shop Clerk", "Cafe Server")
                NpcArchetype.ATHLETE -> listOf("Sunset Track Coach", "Park Runner", "Cycling Enthusiast")
                NpcArchetype.TOURIST -> listOf("City Sightseer", "Street Photographer", "Weekend Traveler")
                NpcArchetype.BUSINESS_PROFESSIONAL -> listOf("Creative Agency Lead", "Media Producer", "Hospitality Director")
                NpcArchetype.OFFICE_WORKER -> listOf("Digital Designer", "Software Engineer", "Marketing Planner")
                else -> listOf("Sunset Local", "Neighborhood Musician", "Plaza Regular")
            }
            DistrictId.RESIDENTIAL_NEIGHBORHOOD -> when (archetype) {
                NpcArchetype.CASUAL_PEDESTRIAN -> listOf("Oakridge Homeowner", "Elementary Teacher", "Community Gardener", "Retired Bookkeeper")
                NpcArchetype.ATHLETE -> listOf("Morning Jogger", "Yoga Instructor", "Neighborhood Cyclist")
                NpcArchetype.OFFICE_WORKER -> listOf("Remote Systems Analyst", "Local Accountant", "Insurance Advisor")
                NpcArchetype.SHOP_WORKER -> listOf("Corner Grocer", "Neighborhood Florist", "Bakery Assistant")
                else -> listOf("Oakridge Resident", "Suburban Commuter")
            }
            DistrictId.INDUSTRIAL_DISTRICT -> when (archetype) {
                NpcArchetype.INDUSTRIAL_WORKER -> listOf("Container Crane Operator", "Dock Inventory Lead", "Marine Welder", "Freight Handler")
                NpcArchetype.CONSTRUCTION_WORKER -> listOf("Structural Ironworker", "Site Safety Inspector", "Heavy Equipment Tech")
                NpcArchetype.SECURITY_PERSONNEL -> listOf("Yard Gate Officer", "Harbor Patrol Guard")
                else -> listOf("Warehouse Dispatch Clerk", "Fleet Mechanic")
            }
            DistrictId.COASTAL_WATERFRONT -> when (archetype) {
                NpcArchetype.TOURIST -> listOf("Bayfront Vacationer", "Marina Visitor", "Travel Blogger", "Ferry Passenger")
                NpcArchetype.ATHLETE -> listOf("Boardwalk Runner", "Open-Water Swimmer", "Volleyball Player")
                NpcArchetype.SHOP_WORKER -> listOf("Boardwalk Gelato Vendor", "Marina Charter Clerk", "Surf Shop Attendant")
                else -> listOf("Coastal Artist", "Harbor Walk Regular", "Sailboat Crew")
            }
            DistrictId.GOVERNMENT_CIVIC -> when (archetype) {
                NpcArchetype.MEDICAL_PERSONNEL -> listOf("Emergency Room Nurse", "Clinical Pharmacist", "Hospital Paramedic", "Surgical Resident")
                NpcArchetype.SECURITY_PERSONNEL -> listOf("Civic Hall Officer", "Courthouse Marshal", "Campus Patrol Guard")
                NpcArchetype.BUSINESS_PROFESSIONAL -> listOf("Municipal Policy Advisor", "City Budget Director", "Public Works Attorney")
                NpcArchetype.OFFICE_WORKER -> listOf("Records Archivist", "City Planning Clerk", "Permit Specialist")
                else -> listOf("Civic Volunteer", "Public Affairs Writer")
            }
            DistrictId.TRANSPORTATION_HUB -> when (archetype) {
                NpcArchetype.OFFICE_WORKER -> listOf("Station Ticketing Agent", "Freight Scheduling Clerk", "Transit Operations Analyst")
                NpcArchetype.TOURIST -> listOf("Express Rail Traveler", "Regional Sightseer", "Connecting Passenger")
                NpcArchetype.CONSTRUCTION_WORKER -> listOf("Track Maintenance Tech", "Signal Electrician", "Bridge Crew Engineer")
                NpcArchetype.SECURITY_PERSONNEL -> listOf("Terminal Security Officer", "Concourse Safety Warden")
                else -> listOf("Daily Rail Commuter", "Courier Runner")
            }
            DistrictId.COUNTRYSIDE_HILLS -> when (archetype) {
                NpcArchetype.TOURIST -> listOf("Scenic Trail Backpacker", "Landscape Photographer", "Weekend Hiker")
                NpcArchetype.ATHLETE -> listOf("Hill Trail Runner", "Ridge Trekker", "Endurance Cyclist")
                else -> listOf("Pinecrest Orchard Keeper", "Countryside Caretaker", "Hillside Naturalist")
            }
        }
        return specific
    }

    /**
     * District-flavored background fragments combined deterministically with personality tone.
     */
    fun backgroundClausesFor(district: DistrictId): List<String> = when (district) {
        DistrictId.DOWNTOWN_FINANCIAL -> listOf(
            "Works in the glass financial towers and navigates downtown crosswalks like clockwork.",
            "Spends long weekdays along the skyline avenues and values efficient city transit.",
            "Moved to Infinity Bay for the financial district and knows every downtown shortcut."
        )
        DistrictId.SUNSET_DISTRICT -> listOf(
            "Loves the golden-hour bustle around Sunset Avenue and the lively shops near Infinity Plaza.",
            "Grew up a few blocks from Sunset Park and keeps up with every neighborhood café.",
            "Frequently walks between the auto dealership corridor and the central promenade."
        )
        DistrictId.RESIDENTIAL_NEIGHBORHOOD -> listOf(
            "Lives on a quiet tree-lined street in Oakridge and enjoys peaceful afternoon strolls.",
            "Knows most neighbors by first name and appreciates calm, well-kept sidewalks.",
            "Balances work in town with relaxed evenings around the residential cul-de-sacs."
        )
        DistrictId.INDUSTRIAL_DISTRICT -> listOf(
            "Works practical shifts near the shipping yards and keeps sharp eyes around heavy trucks.",
            "Has spent years keeping Infinity Bay's harbor freight and warehouses running smoothly.",
            "Prefers straightforward routines and reliable work boots along the industrial avenues."
        )
        DistrictId.COASTAL_WATERFRONT -> listOf(
            "Drawn to the ocean breeze along Golden Sands Beach and the lively marina boardwalk.",
            "Spends free afternoons watching sailboats pass beneath the coastal bridge.",
            "Enjoys the relaxed seaside rhythm far from downtown's tight deadlines."
        )
        DistrictId.GOVERNMENT_CIVIC -> listOf(
            "Dedicated to public service around Civic Plaza and Infinity General Hospital.",
            "Takes pride in keeping the municipal quarter orderly, welcoming, and safe.",
            "Regularly walks between the courthouse steps and the hospital courtyard."
        )
        DistrictId.TRANSPORTATION_HUB -> listOf(
            "Passes through the central rail and highway concourse daily and tracks every route.",
            "Accustomed to fast-moving traveler crowds and tight commuter connections.",
            "Knows the fastest avenues linking the transit interchange to every district in town."
        )
        DistrictId.COUNTRYSIDE_HILLS -> listOf(
            "Prefers fresh pine air on the Pinecrest ridge trails over crowded downtown intersections.",
            "Comes up to the northern hills for panoramic bay views and quiet woodland paths.",
            "Knows the winding hillside roads and scenic overlooks above Infinity Bay."
        )
    }

    fun personalityTagline(personality: NpcPersonalityTraits): String = when (personality.interactionTone()) {
        NpcInteractionTone.WARM -> "Quick to smile and happy to chat with passersby."
        NpcInteractionTone.COMPOSED -> "Keeps a steady, observant pace around the city."
        NpcInteractionTone.HURRIED -> "Always watching the clock and moving with purpose."
        NpcInteractionTone.CAUTIOUS -> "Prefers personal space and stays alert near traffic."
        NpcInteractionTone.BLUNT -> "Direct and no-nonsense when interrupted on the street."
    }
}
