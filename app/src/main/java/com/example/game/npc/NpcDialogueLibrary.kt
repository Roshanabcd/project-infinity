package com.example.game.npc

import com.example.game.world.DistrictId

/**
 * Phase 3.3.2 Offline Authored Dialogue Content Library:
 * - Bespoke multi-topic voice lines for all 16 persistent district residents
 * - Occupation- and archetype-aware conversation branches across all 10 archetypes
 * - District-specific neighborhood commentary and local tips across all 8 districts
 * - Personality-modulated openings, introductions, casual exchanges, landmark commentary, and natural closings
 * - 100% original offline content; zero cloud AI or external APIs
 */
object NpcDialogueLibrary {

    /**
     * Bespoke conversation profile for a persistent important resident (2 per district, 16 total).
     */
    data class ResidentDialogueProfile(
        val identityId: String,
        val openingFirst: String,
        val openingReturning: String,
        val introLine: String,
        val workInsight: String,
        val districtTake: String,
        val warmFollowUp: String,
        val directFollowUp: String,
        val closingLine: String
    )

    val importantResidentProfiles: Map<String, ResidentDialogueProfile> = listOf(
        // Sunset District
        ResidentDialogueProfile(
            identityId = "imp_sunset_maya_solis",
            openingFirst = "Hey there! You caught me between espresso pours — I'm Maya Solis. Good to see a fresh face on Sunset Boulevard.",
            openingReturning = "Welcome back! Still making the rounds on Sunset Boulevard? Good seeing you again.",
            introLine = "I run the corner roaster just off Infinity Plaza. Half the neighborhood passes my counter before noon, so I hear every story in Sunset.",
            workInsight = "Small-batch coastal roasts keep me busy from sunrise on, especially when folks stroll over from the auto strip for a midday cup.",
            districtTake = "Sunset District hits its stride right at golden hour — warm light off the awnings, steady foot traffic, and none of Downtown's rush.",
            warmFollowUp = "Appreciate that! If you're exploring on foot, loop around Infinity Plaza and Sunset Park — best energy in the city.",
            directFollowUp = "Fair enough, I'll keep it short — grab a breather by Sunset Park if the avenue starts feeling crowded.",
            closingLine = "Take care out there! Stop by whenever you're back on Sunset Avenue."
        ),
        ResidentDialogueProfile(
            identityId = "imp_sunset_devon_mercer",
            openingFirst = "Hey — quick pause between test laps. Devon Mercer, lead tuner over at Apex Auto. What's up?",
            openingReturning = "Back again? Hope your ride's holding alignment. What do you need?",
            introLine = "I dial in coastal suspension and brake setups out of Sunset Garage. If it has four wheels or two, I've probably tuned one this week.",
            workInsight = "Half the city drives straight from smooth avenues onto Pinecrest hills or beach sand — getting damper balance right takes real seat time.",
            districtTake = "Sunset's got clean tarmac and wide sightlines, plus the dealership strip is right next door when you want to tweak paint or rims.",
            warmFollowUp = "Glad someone appreciates proper setup work. Take a car up to Pinecrest Hills once — you'll feel every camber tweak.",
            directFollowUp = "Gotcha, straight to the point. Respect that. Watch the curb lips near the plaza turn.",
            closingLine = "Alright, back to the wrench for me. Keep the rubber side down."
        ),

        // Downtown Financial
        ResidentDialogueProfile(
            identityId = "imp_downtown_julian_vance",
            openingFirst = "Make it brief. Julian Vance, Skyline Asset Director — I'm between tower briefings.",
            openingReturning = "Again? My calendar didn't get any lighter since last time. What is it?",
            introLine = "I oversee maritime trade portfolios out of the central financial tower. Every cargo ship entering Infinity Bay touches a ledger upstairs.",
            workInsight = "Precision matters here. Late meetings cost six figures, which is why Downtown pedestrians move twice as fast as the beachfront crowd.",
            districtTake = "Downtown Financial is the engine of Infinity Bay — clean steel, synchronized signals, and zero room for dawdling in the crosswalk.",
            warmFollowUp = "Polite enough, I'll give you that. If you want to see where the city's scale really shows, look up from the central plaza.",
            directFollowUp = "Finally, someone who values efficiency. Stick to the main avenues if you're crossing Downtown quickly.",
            closingLine = "Back on the clock. Stay clear of the rush."
        ),
        ResidentDialogueProfile(
            identityId = "imp_downtown_priya_subramanian",
            openingFirst = "Hello! Priya Subramanian — I was just studying the afternoon shadow lines across the towers. How's your walk going?",
            openingReturning = "Oh, hi again! Always lovely running into a familiar traveler downtown.",
            introLine = "I'm a Metro Urban Architect. My team helped plan the pedestrian skywalks and recessed tower lobbies that keep these blocks breathable.",
            workInsight = "Designing for a coastal city means balancing sun angles, ocean breeze corridors, and safe curb clearances for both walkers and traffic.",
            districtTake = "People assume Downtown is only glass and deadlines, but look closely at the podium setbacks — every corner frames a view toward the bay.",
            warmFollowUp = "Thank you! Walking these blocks slowly is honestly the best way to notice the limestone facades and plaza plantings.",
            directFollowUp = "Good eye for practicality — the straight east-west avenues connect cleanly from Downtown right into Sunset and Transit.",
            closingLine = "Enjoy the skyline! Safe walking out there."
        ),

        // Residential Neighborhood
        ResidentDialogueProfile(
            identityId = "imp_residential_clara_lindholm",
            openingFirst = "Good afternoon! I'm Clara Lindholm from the Oakridge branch library. Always nice to pause for a chat on a quiet block.",
            openingReturning = "Well hello again! So glad to see you strolling through Oakridge.",
            introLine = "I curate Infinity Bay's local history archives at the neighborhood library — old harbor maps, street photographs, and family chronicles.",
            workInsight = "Most afternoons I sort donated coastal postcards and walk these shaded sidewalks to clear my head after cataloging.",
            districtTake = "Oakridge is the gentlest corner of the city — front porches, tidy hedges, and neighbors who still wave across the street.",
            warmFollowUp = "That's kind of you to say! Take your time along the tree-lined lanes; there's no rush in this neighborhood.",
            directFollowUp = "Of course, no need to linger — the southern avenues will take you right back toward Sunset or the hills.",
            closingLine = "Have a peaceful afternoon, friend. Do come by Oakridge again."
        ),
        ResidentDialogueProfile(
            identityId = "imp_residential_hector_alvarez",
            openingFirst = "Afternoon. Hector Alvarez — Neighborhood Watch here in Oakridge. Everything alright on your end?",
            openingReturning = "Seen you around these blocks earlier. Keeping things peaceful out here?",
            introLine = "Retired civil inspector. Now I walk Oakridge checking streetlamp sightlines, crosswalk markings, and making sure drivers respect the speed limit.",
            workInsight = "Thirty years inspecting city infrastructure teaches you to spot a worn curb or a blind corner from half a block away.",
            districtTake = "Residential streets stay quiet because folks look out for each other. No hot-rodding through the cul-de-sacs if I can help it.",
            warmFollowUp = "Good attitude. Respectful visitors are always welcome on Oakridge sidewalks.",
            directFollowUp = "Straight answer — I like that. Keep to the marked crosswalks by the avenue and you're golden.",
            closingLine = "Stay alert out there. Have a safe walk."
        ),

        // Industrial District
        ResidentDialogueProfile(
            identityId = "imp_industrial_sergei_volkov",
            openingFirst = "Keep it moving or make it quick. Sergei Volkov, Harbor Freight Foreman — crane shift doesn't wait.",
            openingReturning = "Still wandering the freight yards? Watch your boots and talk fast.",
            introLine = "I run the southern container dock crews. Heavy steel, tight turnarounds, and zero tolerance for folks daydreaming near truck lanes.",
            workInsight = "Every van and delivery rig rolling through Infinity Bay starts down here. Miss one loading window and the whole port backs up.",
            districtTake = "Industrial District isn't built for postcards — it's grit, cranes, diesel, and honest work keeping the rest of the bay supplied.",
            warmFollowUp = "Hmph. Not bad manners for a civilian. Just stay on the outer walkway when freight rigs turn wide.",
            directFollowUp = "Now you're talking my language. Short, clear, done. Follow the north road out if you want cleaner air.",
            closingLine = "Shift's calling. Watch the blind spots around the yard."
        ),
        ResidentDialogueProfile(
            identityId = "imp_industrial_keiko_tanaka",
            openingFirst = "Hi there — Keiko Tanaka, Port Logistics Engineer. Just checking the delivery lane flow. Need a hand?",
            openingReturning = "Hey again! Navigating the industrial avenues alright?",
            introLine = "I map out freight timing between the harbor warehouses and the Transit Highway interchange so heavy rigs don't clog city intersections.",
            workInsight = "It's basically a giant moving puzzle — balancing dock bays, signal cycles, and turn clearances across the whole south side.",
            districtTake = "Once you understand how the docks link to the highway overpass, the Industrial District makes total architectural sense.",
            warmFollowUp = "Thanks! Most people rush past the warehouses, so it's nice talking with someone curious about how the city ticks.",
            directFollowUp = "Practical mindset — if you're heading north fast, the main boulevard links straight toward Downtown and Transit.",
            closingLine = "Good talking with you! Stay safe near the loading lanes."
        ),

        // Coastal Waterfront
        ResidentDialogueProfile(
            identityId = "imp_coastal_mateo_delgado",
            openingFirst = "Hey, welcome to the coast! Mateo Delgado — I teach surf and paddleboard down on Golden Sands. Great breeze today, right?",
            openingReturning = "Yo, good to see you back by the water! Swell's looking super clean this afternoon.",
            introLine = "I run sunrise paddleboard sessions off Golden Sands Beach and spend my afternoons jogging the boardwalk and chatting with locals.",
            workInsight = "Reading the bay swell and wind shifts beats staring at a desk any day — plus golden hour turns the whole shoreline turquoise and amber.",
            districtTake = "Coastal Waterfront is where Infinity Bay exhales. Palm shade, salt air, and the marina bridge glowing right over the harbor.",
            warmFollowUp = "Love the vibe! Walk out toward the marina boardwalk if you haven't yet — you can see the whole skyline across the water.",
            directFollowUp = "All good, no slowdown needed — hit the boardwalk straight west for the best view of the surf.",
            closingLine = "Catch you later! Enjoy the ocean air."
        ),
        ResidentDialogueProfile(
            identityId = "imp_coastal_nadia_osei",
            openingFirst = "Hi there! I'm Nadia Osei, marine biologist down at the bayfront. Pausing to enjoy the harbor view?",
            openingReturning = "Hello again! The tide's shifted nicely since we last spoke.",
            introLine = "I monitor tidal currents and shoreline seagrass beds along the marina pier and Golden Sands cove.",
            workInsight = "Healthy shallow water is why the bay shifts from bright turquoise near the beach to deep navy out past the breakwater.",
            districtTake = "The Waterfront blends lively boardwalk energy with real coastal ecology — stand still by the pier railings and you can watch the current eddy.",
            warmFollowUp = "Always wonderful meeting someone interested in the bay! The lookout near the marina bridge is my favorite study spot.",
            directFollowUp = "Understood — keep along the coastal promenade for the clearest footpath between the beach and the marina.",
            closingLine = "Take care by the water! Enjoy the rest of golden hour."
        ),

        // Government Civic
        ResidentDialogueProfile(
            identityId = "imp_civic_simone_adeyemi",
            openingFirst = "Hello there. Dr. Simone Adeyemi — just stepping outside Infinity General for five minutes of fresh air. How are you doing?",
            openingReturning = "Good to see you again — staying safe and hydrated out there?",
            introLine = "I lead triage readiness at Infinity General Hospital just across the civic courtyard. Calm preparation saves lives before emergencies even arrive.",
            workInsight = "Hospital shifts move quickly, so even a short walk around the sunlit plaza resets your focus completely.",
            districtTake = "Government Civic is steady and orderly — wide stone steps, clean crosswalks, and quick access between City Hall and the hospital.",
            warmFollowUp = "Thank you, that genuinely means a lot. Enjoy the sunshine and watch those intersections when traffic picks up.",
            directFollowUp = "Clear and concise — I appreciate that in the ER and on the street. Safe travels across town.",
            closingLine = "Take good care of yourself. Back to the ward shortly."
        ),
        ResidentDialogueProfile(
            identityId = "imp_civic_marcus_thorne",
            openingFirst = "Afternoon, citizen. Marcus Thorne, Civic Plaza Security Chief. Everything clear on your end?",
            openingReturning = "Back in the civic quarter. Keep it orderly and you'll have no trouble.",
            introLine = "I coordinate security patrols around City Hall, the courthouse plaza, and the surrounding municipal crosswalks.",
            workInsight = "My job is visibility and prevention — reading crowd flow, spotting stalled traffic early, and keeping the square welcoming for everyone.",
            districtTake = "The Civic Quarter anchors the north-central avenues. Keep an eye on the signalized intersections around the plaza.",
            warmFollowUp = "Appreciated. Courteous citizens make our patrols a lot smoother.",
            directFollowUp = "Understood. Stick to the perimeter avenue if you're heading toward Transit Hub or the coast.",
            closingLine = "Stay safe out there. Moving back on patrol."
        ),

        // Transportation Hub
        ResidentDialogueProfile(
            identityId = "imp_transit_tessa_callahan",
            openingFirst = "Hi — Tessa Callahan, Central Rail Dispatcher. Got about thirty seconds before the next timetable check. What's up?",
            openingReturning = "Hey again — still making good time across Infinity Bay?",
            introLine = "I synchronize regional express rail departures and bus concourse transfers out of the central Transit Hub.",
            workInsight = "When one highway ramp slows down, commuter timing ripples across three districts. Every minute counts on the board.",
            districtTake = "Transportation Hub is the crossroads of the whole city — highway overpass overhead, rail concourses below, and direct links to Downtown.",
            warmFollowUp = "Thanks! Nice hearing someone notice the folks keeping the schedules lined up.",
            directFollowUp = "Crisp and fast — my kind of conversation. The overpass ramps connect straight to every outer district.",
            closingLine = "Next departure's up — have a smooth trip."
        ),
        ResidentDialogueProfile(
            identityId = "imp_transit_omar_haddad",
            openingFirst = "Welcome to the Transit Hub! Omar Haddad, Interchange Inspector — looking for a route or just exploring?",
            openingReturning = "Good to see you back at the concourse! Need another pointer across town?",
            introLine = "I walk the bus bays and overpass approaches helping travelers navigate Infinity Bay's avenues without getting turned around.",
            workInsight = "Between tourists, daily rail commuters, and delivery traffic, no two hours at the interchange ever look quite the same.",
            districtTake = "From right here you're a straight shot from Downtown towers, Civic Plaza, and the coastal highway corridor.",
            warmFollowUp = "Happy to share what I know! If you ever want a landmark bearing, just ask — I've walked every street here.",
            directFollowUp = "Sure thing — main concourse avenue heads straight southwest toward Sunset if you want the fastest line.",
            closingLine = "Safe travels across Infinity Bay! Catch you around the hub."
        ),

        // Countryside Hills
        ResidentDialogueProfile(
            identityId = "imp_countryside_rowan_gallagher",
            openingFirst = "Hey there, traveler! Rowan Gallagher, Pinecrest Trail Warden. Nothing beats the pine air up on the ridge, eh?",
            openingReturning = "Back up in the hills! Glad to see you enjoying the Pinecrest trails again.",
            introLine = "I maintain the ridge footpaths and scenic overlooks above Infinity Bay, clearing fallen branches and greeting hikers along the loop.",
            workInsight = "Walking the elevation changes every morning keeps you sharp — and from the upper bend you can spot the entire bay sparkling below.",
            districtTake = "Countryside Hills gives you space to breathe: tall pines, golden meadow grass, winding roads, and quiet far above city traffic.",
            warmFollowUp = "That's the spirit! Follow the upper footpath toward the ridge overlook when you want the widest view of the skyline.",
            directFollowUp = "Fair play — keep to the packed dirt and paved ridge road if you're heading back down toward Oakridge.",
            closingLine = "Happy trails! Watch your footing on the steeper slopes."
        ),
        ResidentDialogueProfile(
            identityId = "imp_countryside_freya_lindqvist",
            openingFirst = "Oh — hello. I'm Freya Lindqvist. Sorry, I was sketching the pine needles along the slope... nice quiet afternoon, isn't it?",
            openingReturning = "Oh, hi again. It's nice seeing a gentle familiar face up on the ridge.",
            introLine = "I'm a botanical illustrator. I spend afternoons up in Pinecrest sketching native coastal pines, wildflowers, and the light over the valley.",
            workInsight = "Downtown moves a bit too fast for detailed ink work, so these quiet hillside overlooks are basically my outdoor studio.",
            districtTake = "If you stand still up here, you can hear the breeze through the pines instead of car horns — it feels miles away from the city.",
            warmFollowUp = "Thank you so much — that's really thoughtful. The wildflowers near the northern bend look especially bright in this light.",
            directFollowUp = "Oh, of course — I won't keep you. The downhill path leads straight back toward the residential lanes.",
            closingLine = "Take care on the trails... hope you enjoy the view."
        )
    ).associateBy { it.identityId }

    fun pausedActivityPhrase(state: NpcBehaviorState, activityType: NpcActivityType?): String? = when {
        state == NpcBehaviorState.SIT || activityType == NpcActivityType.BENCH_SIT ->
            "Just taking a quick breather on this bench."
        activityType == NpcActivityType.SHOP_WINDOW ->
            "Was just eyeing the storefront display here."
        activityType == NpcActivityType.BUS_STOP_WAIT ->
            "Just waiting by the transit stop for a minute."
        activityType == NpcActivityType.WATERFRONT_GAZE ->
            "Just watching the light off the water."
        activityType == NpcActivityType.PARK_JOG || state == NpcBehaviorState.JOG ->
            "Catching my breath mid-jog for a second."
        activityType == NpcActivityType.WAREHOUSE_WORK ->
            "Pausing between yard checks for a moment."
        activityType == NpcActivityType.SOCIAL_CHAT ->
            "Stepping aside from the sidewalk chat for a second."
        activityType == NpcActivityType.FUEL_STATION_WAIT ->
            "Just taking a quick pause near the station."
        else -> null
    }

    fun ambientOpeningVariants(
        id: NpcIdentityProfile,
        tone: NpcInteractionTone,
        district: DistrictId,
        returning: Boolean,
        activityNote: String?
    ): List<String> {
        val distName = district.displayName
        val role = id.occupation
        val actSuffix = if (activityNote != null) " $activityNote" else ""
        return when (tone) {
            NpcInteractionTone.WARM -> if (returning) {
                listOf(
                    "Hey again! Good seeing a friendly face back around $distName.$actSuffix",
                    "Welcome back! Still exploring $distName? Always happy to chat.",
                    "Oh, hi again! $distName's feeling even livelier now, isn't it?"
                )
            } else {
                listOf(
                    "Hey there! I'm ${id.fullName}, $role here in $distName.$actSuffix What's on your mind?",
                    "Hi! Always nice meeting someone new around $distName.$actSuffix How's your afternoon going?",
                    "Welcome to $distName! I'm ${id.fullName}.$actSuffix Need a local pointer or just saying hello?"
                )
            }

            NpcInteractionTone.BLUNT -> if (returning) {
                listOf(
                    "Again? Look, I'm on a tight shift as $role. Keep it short.",
                    "Still around $distName? Say what you need — I've got places to be."
                )
            } else {
                listOf(
                    "Make it quick. ${id.fullName}, $role — got things to handle in $distName.",
                    "Watch where you stop on $distName sidewalks. What do you need?"
                )
            }

            NpcInteractionTone.HURRIED -> if (returning) {
                listOf(
                    "Hi again — still watching the clock across $distName. Quick question?",
                    "Hey! Running tight on schedule today, but I've got half a minute."
                )
            } else {
                listOf(
                    "Hi, ${id.fullName} — $role.$actSuffix Bit pressed for time across $distName right now.",
                    "Afternoon! Moving between stops in $distName — what can I help you with?",
                    "Quick hello — schedules in $distName don't wait for anyone."
                )
            }

            NpcInteractionTone.CAUTIOUS -> if (returning) {
                listOf(
                    "Oh — hello again. Still walking through $distName?",
                    "Hi there. Glad to see you again — traffic's been brisk around $distName."
                )
            } else {
                listOf(
                    "Oh — hello. I'm ${id.fullName}.$actSuffix Quiet enough spot here in $distName, isn't it?",
                    "Hi there. Just passing through $distName.$actSuffix Did you need something?",
                    "Hello. Watch the curb lanes out here — vehicles come through $distName pretty quick."
                )
            }

            NpcInteractionTone.COMPOSED -> if (returning) {
                listOf(
                    "Good to cross paths again in $distName. How's the city treating you?",
                    "Hello again. Enjoying the golden hour around $distName?"
                )
            } else {
                listOf(
                    "Good afternoon — ${id.fullName}, $role here in $distName.$actSuffix How can I help?",
                    "Hello there. Pleasant walk through $distName today.$actSuffix",
                    "Afternoon! Passing through $distName too?"
                )
            }
        }
    }

    fun introductionVariants(
        id: NpcIdentityProfile,
        tone: NpcInteractionTone
    ): List<String> {
        val role = id.occupation
        val home = id.homeDistrict.displayName
        val bg = id.backgroundSummary
        return when (tone) {
            NpcInteractionTone.WARM -> listOf(
                "Pleasure meeting you! I'm ${id.fullName}, working as a $role in $home. $bg",
                "Nice to meet you properly — ${id.fullName}, $role. $bg"
            )
            NpcInteractionTone.BLUNT -> listOf(
                "Name's ${id.fullName}. $role out of $home. Nothing fancy — just putting in the hours.",
                "${id.fullName}, $role. $home keeps me busy enough without small talk."
            )
            NpcInteractionTone.HURRIED -> listOf(
                "${id.fullName} — $role based in $home. Always juggling two errands at once around here.",
                "I'm ${id.fullName}, $role. $bg"
            )
            NpcInteractionTone.CAUTIOUS -> listOf(
                "I'm ${id.fullName}... I work as a $role over in $home. Just prefer keeping a steady, quiet routine.",
                "Oh, sure — ${id.fullName}, $role. $bg"
            )
            NpcInteractionTone.COMPOSED -> listOf(
                "Good to meet you. ${id.fullName}, $role in $home. $bg",
                "I'm ${id.fullName} — $role. Spend most of my week around $home."
            )
        }
    }

    fun occupationCommentary(
        archetype: NpcArchetype,
        occupation: String,
        tone: NpcInteractionTone,
        seed: Int
    ): String {
        val pool = when (archetype) {
            NpcArchetype.BUSINESS_PROFESSIONAL -> listOf(
                "Working as a $occupation keeps my calendar packed — half my day is meetings, the other half is beating Downtown lights.",
                "As a $occupation, you learn fast how closely Infinity Bay's harbor trade and financial towers depend on each other.",
                "Every morning as a $occupation starts with reports and ends with a brisk walk to clear my head."
            )
            NpcArchetype.OFFICE_WORKER -> listOf(
                "Being a $occupation means plenty of screen time, so stepping onto the sunlit avenue for a walk is the best part of the day.",
                "Things stay steady as a $occupation — deadlines roll in waves, and good coffee along Sunset keeps the team running.",
                "Working as a $occupation gives you a front-row view of the city's weekday rhythm."
            )
            NpcArchetype.TOURIST -> listOf(
                "Being out here as a $occupation is a treat — from the skyline towers to Golden Sands Beach, every block feels like a new postcard.",
                "As a $occupation, I've been trying to see all eight districts on foot before sunset.",
                "Honestly, exploring Infinity Bay as a $occupation exceeded expectations — the marina bridge view alone is worth the trip."
            )
            NpcArchetype.CONSTRUCTION_WORKER -> listOf(
                "Working as a $occupation keeps you on your toes — solid sidewalks, bridges, and curbing don't maintain themselves.",
                "As a $occupation, I notice every seam in the asphalt and every structural beam overhead. Good crew out here, though.",
                "Long shifts as a $occupation, sure, but you can actually point at the roads and buildings you helped keep standing."
            )
            NpcArchetype.INDUSTRIAL_WORKER -> listOf(
                "Putting in hours as a $occupation down near the freight corridors teaches you patience around heavy rigs and tight docks.",
                "As a $occupation, you see the real backbone of the city — crates in, delivery vans out, sunrise to dusk.",
                "Work as a $occupation is straightforward: show up on time, respect the machinery, and watch your footing."
            )
            NpcArchetype.ATHLETE -> listOf(
                "Staying sharp as a $occupation means chasing elevation up Pinecrest or pacing clean miles along the waterfront.",
                "As a $occupation, Infinity Bay's sidewalks and coastal promenades make training feel effortless.",
                "Good footwear and steady cadence — that's half the secret as a $occupation."
            )
            NpcArchetype.CASUAL_PEDESTRIAN -> listOf(
                "Being a $occupation around here gives you time to notice the small details — fresh blooms, quiet porches, and friendly faces.",
                "As a $occupation, I've watched this neighborhood grow without losing its calm afternoon pace.",
                "Nothing beats wrapping up my day as a $occupation with a relaxed stroll under the golden-hour light."
            )
            NpcArchetype.SHOP_WORKER -> listOf(
                "Working as a $occupation means meeting everyone from hurried executives to laid-back beachgoers all in one afternoon.",
                "As a $occupation, you hear the pulse of the street first — new cars at Sunset Garage, busy trains, everything.",
                "Foot traffic keeps things lively as a $occupation. Always good welcoming folks onto the block."
            )
            NpcArchetype.SECURITY_PERSONNEL -> listOf(
                "On duty as a $occupation, you scan crosswalks, corners, and traffic flow automatically — calm streets start with staying observant.",
                "As a $occupation, most days are quiet thanks to folks watching signals and giving each other room.",
                "Working as a $occupation means keeping a level head and knowing every landmark in case someone needs help."
            )
            NpcArchetype.MEDICAL_PERSONNEL -> listOf(
                "Shifts as a $occupation near Infinity General can get intense, so five quiet minutes outside in the sun makes a world of difference.",
                "As a $occupation, my number-one advice to everyone walking the avenues is simple: hydrate and don't rush red crosswalks.",
                "Working as a $occupation reminds you how much a supportive neighborhood matters."
            )
        }
        val base = pool[(seed and 0x7FFFFFFF) % pool.size]
        return when (tone) {
            NpcInteractionTone.BLUNT -> "$base That's all there is to it."
            NpcInteractionTone.HURRIED -> "$base Anyway, clock's always ticking."
            NpcInteractionTone.WARM -> "$base Honestly, I wouldn't trade it."
            else -> base
        }
    }

    fun districtCommentary(
        district: DistrictId,
        tone: NpcInteractionTone,
        seed: Int
    ): String {
        val pool = when (district) {
            DistrictId.SUNSET_DISTRICT -> listOf(
                "Sunset District has the best golden-hour glow in Infinity Bay — lively shops, Infinity Plaza, and Sunset Garage all within a short walk.",
                "Everyone ends up passing through Sunset eventually. Between the park benches and the boulevard strip, there's always something moving.",
                "If you like walking, Sunset Avenue links smoothly into Downtown to the east and the coast out west."
            )
            DistrictId.DOWNTOWN_FINANCIAL -> listOf(
                "Downtown Financial runs on tight signal cycles and tall glass towers — brisk sidewalks, sharp turns, and nonstop commuter flow.",
                "Stand near the financial plaza and look up — the recessed lobbies and skywalk lines catch the late sun beautifully.",
                "Traffic picks up quickly through Downtown avenues, so timing the crosswalk lights saves a lot of waiting."
            )
            DistrictId.RESIDENTIAL_NEIGHBORHOOD -> listOf(
                "Oakridge is easily the calmest pocket of town — shaded sidewalks, tidy front yards, and gentle neighborhood traffic.",
                "Folks come back to the Residential Neighborhood to unwind after Downtown shifts. Quiet streets and plenty of benches.",
                "It's a pleasant walk from these tree-lined blocks up toward Pinecrest Hills or back east to Sunset."
            )
            DistrictId.INDUSTRIAL_DISTRICT -> listOf(
                "The Industrial District keeps Infinity Bay supplied — container stacks, warehouse bays, and heavy delivery rigs heading up the avenue.",
                "It's louder and dustier down by the yards, sure, but the road connections out toward the highway interchange are rock solid.",
                "Watch the wide corners around the loading docks — freight vehicles take extra room turning in."
            )
            DistrictId.COASTAL_WATERFRONT -> listOf(
                "Coastal Waterfront is hard to beat: palm trees, Golden Sands Beach, and the marina bridge spanning clear turquoise water.",
                "The ocean breeze cools the boardwalk right down in the afternoon. Great stretch for jogging or watching boats drift by.",
                "You can follow the coastal promenade all the way from the sandy beach over toward the marina harbor."
            )
            DistrictId.GOVERNMENT_CIVIC -> listOf(
                "Government Civic centers around City Hall and Infinity General Hospital — broad stone plazas, clean landscaping, and orderly crosswalks.",
                "This quarter feels steadier than Downtown, with wide sightlines across the civic steps and courtyard benches.",
                "Security and hospital staff keep the civic avenues calm and well-monitored all afternoon."
            )
            DistrictId.TRANSPORTATION_HUB -> listOf(
                "The Transportation Hub ties the entire city together — rail concourses, bus platforms, and highway overpass ramps branching in every direction.",
                "You'll see commuters, tourists, and delivery vans crossing paths here every minute. Fast pace, clear signage.",
                "If you need to get across Infinity Bay quickly by car or foot, the Transit Hub avenues are the cleanest shortcut."
            )
            DistrictId.COUNTRYSIDE_HILLS -> listOf(
                "Pinecrest Countryside feels a world away from city signals — tall pines, wildflower slopes, and panoramic views back over the bay.",
                "The winding hillside roads are a favorite for cyclists and weekend drivers, though the steeper climbs test your stamina on foot.",
                "Take a breather at one of the northern ridge bends — you can spot Downtown's skyline and the coastline together."
            )
        }
        val base = pool[((seed ushr 3) and 0x7FFFFFFF) % pool.size]
        return when (tone) {
            NpcInteractionTone.BLUNT -> "Here's the short version: $base"
            NpcInteractionTone.CAUTIOUS -> "From what I've noticed, $base"
            else -> base
        }
    }

    fun followUpReaction(
        tone: NpcInteractionTone,
        choiceTone: DialogueChoiceTone,
        district: DistrictId,
        seed: Int
    ): String {
        val distName = district.displayName
        val pick = (seed and 0x7FFFFFFF) % 2
        return when (tone) {
            NpcInteractionTone.WARM -> when (choiceTone) {
                DialogueChoiceTone.FRIENDLY, DialogueChoiceTone.EMPATHETIC ->
                    if (pick == 0) {
                        "Appreciate you saying that! People taking a moment to chat is what makes $distName feel like home."
                    } else {
                        "Right? Always brightens the afternoon talking with someone who actually enjoys the city."
                    }
                DialogueChoiceTone.DIRECT ->
                    "Ha, fair enough — straight to business! Still glad we crossed paths around $distName."
                else ->
                    "Glad to share! Infinity Bay's got plenty of hidden corners if you keep exploring past $distName."
            }

            NpcInteractionTone.BLUNT -> when (choiceTone) {
                DialogueChoiceTone.DIRECT ->
                    "Good — someone who doesn't waste breath. Respect that. Stay sharp around $distName."
                DialogueChoiceTone.EMPATHETIC ->
                    "Hmph. At least you get how busy a real shift gets. Appreciate the nod."
                else ->
                    "Alright, enough small talk. I've got work waiting on the next block."
            }

            NpcInteractionTone.HURRIED -> when (choiceTone) {
                DialogueChoiceTone.DIRECT, DialogueChoiceTone.EMPATHETIC ->
                    "Thanks for understanding — tight schedule today! Hope your route through $distName stays clear."
                else ->
                    "Wish I could stay and chat longer, really, but I'm already two minutes behind."
            }

            NpcInteractionTone.CAUTIOUS -> when (choiceTone) {
                DialogueChoiceTone.FRIENDLY, DialogueChoiceTone.EMPATHETIC ->
                    "Thanks — that's actually really reassuring. Sometimes the avenues feel hectic, so a polite chat is nice."
                DialogueChoiceTone.DIRECT ->
                    "Oh — right, got it. I'll try not to hold you up here in $distName."
                else ->
                    "I appreciate you asking politely. Stay safe crossing the busier streets nearby."
            }

            NpcInteractionTone.COMPOSED -> when (choiceTone) {
                DialogueChoiceTone.CURIOUS ->
                    "Good question — the best way to know Infinity Bay is walking from $distName out toward the water or the hills."
                DialogueChoiceTone.EMPATHETIC ->
                    "Thank you. Keeping a steady rhythm makes every afternoon in $distName go smoothly."
                else ->
                    "Well put. Always good exchanging a few words with a fellow traveler."
            }
        }
    }

    fun impatientWrapUpLine(id: NpcIdentityProfile, tone: NpcInteractionTone): String = when (tone) {
        NpcInteractionTone.BLUNT -> "Alright, that's all the time I've got. Moving on."
        NpcInteractionTone.HURRIED -> "Sorry — really have to run now! Catch you around ${id.homeDistrict.displayName}."
        else -> "I should get back to my walk before the afternoon slips away. Take care!"
    }

    fun closingVariants(
        id: NpcIdentityProfile,
        tone: NpcInteractionTone,
        fromDirections: Boolean
    ): List<String> = when (tone) {
        NpcInteractionTone.WARM -> if (fromDirections) {
            listOf(
                "Anytime! Enjoy exploring the city — see you around ${id.homeDistrict.displayName}!",
                "Happy I could point the way! Have a wonderful walk out there."
            )
        } else {
            listOf(
                "So nice talking with you! Have a great afternoon in Infinity Bay.",
                "Take care, friend! Wave next time you're back in ${id.homeDistrict.displayName}."
            )
        }
        NpcInteractionTone.BLUNT -> listOf(
            "Alright, clear out — got work to finish.",
            "Later. Stay sharp near the traffic lanes."
        )
        NpcInteractionTone.HURRIED -> listOf(
            "Gotta dash — have a good one!",
            "Off I go! Safe travels across town."
        )
        NpcInteractionTone.CAUTIOUS -> listOf(
            "Take care out there... nice talking with you.",
            "Goodbye — watch the crosswalks on your way."
        )
        NpcInteractionTone.COMPOSED -> listOf(
            "Good speaking with you. Enjoy the rest of your afternoon.",
            "Safe travels around Infinity Bay. Until next time."
        )
    }

    fun landmarkFlavorNote(landmarkName: String): String = when {
        landmarkName.contains("Beach", ignoreCase = true) || landmarkName.contains("Sand", ignoreCase = true) ->
            "Great spot if you want open ocean views and cooler salt air."
        landmarkName.contains("Marina", ignoreCase = true) || landmarkName.contains("Bridge", ignoreCase = true) ->
            "The waterfront bridge gives one of the best skyline angles in town."
        landmarkName.contains("Hospital", ignoreCase = true) || landmarkName.contains("General", ignoreCase = true) ->
            "Easy to spot by the bright civic courtyard and wide walkways."
        landmarkName.contains("Garage", ignoreCase = true) || landmarkName.contains("Apex", ignoreCase = true) ->
            "Handy stop whenever you want to tune paint, rims, or repair a ride."
        landmarkName.contains("Tower", ignoreCase = true) || landmarkName.contains("Financial", ignoreCase = true) ->
            "You can't miss the glass facade rising right above the downtown avenues."
        landmarkName.contains("Park", ignoreCase = true) || landmarkName.contains("Plaza", ignoreCase = true) ->
            "Plenty of shaded benches and calm footpaths around the square."
        landmarkName.contains("Transit", ignoreCase = true) || landmarkName.contains("Hub", ignoreCase = true) || landmarkName.contains("Overpass", ignoreCase = true) ->
            "Major crossroads — connects smoothly to nearly every district."
        landmarkName.contains("Pinecrest", ignoreCase = true) || landmarkName.contains("Hill", ignoreCase = true) ->
            "Steeper climb on foot, so pace your stamina — the bay vista is worth it."
        landmarkName.contains("Harbor", ignoreCase = true) || landmarkName.contains("Dock", ignoreCase = true) || landmarkName.contains("Industrial", ignoreCase = true) ->
            "Watch for delivery vans turning near the freight lanes there."
        else ->
            "Easy landmark to orient yourself from if you're exploring on foot."
    }

    /**
     * Phase 3.3.4 Returning-player recognition openings tailored by relationship tier,
     * NPC personality tone, and remembered past interactions/incidents.
     */
    fun returningRecognitionOpening(
        id: NpcIdentityProfile,
        tone: NpcInteractionTone,
        district: DistrictId,
        memory: NpcMemorySnapshot
    ): String {
        val distName = district.displayName
        val firstName = id.fullName.substringBefore(' ').ifBlank { id.fullName }
        val negEvent = memory.lastNegativeIncident?.type

        return when {
            memory.tier == NpcRelationshipTier.HOSTILE -> when (negEvent) {
                NpcMemoryEventType.VEHICLE_IMPACT -> when (tone) {
                    NpcInteractionTone.BLUNT -> "You again?! You clipped me with your ride earlier — back off unless you're apologizing."
                    NpcInteractionTone.CAUTIOUS -> "Stay back! I remember you hitting me with that vehicle — what do you want?"
                    else -> "Seriously? After knocking into me with your vehicle earlier, you've got nerve walking right up."
                }
                NpcMemoryEventType.VEHICLE_NEAR_MISS -> when (tone) {
                    NpcInteractionTone.BLUNT -> "Easy! I remember you nearly running me off the curb. Keep it short."
                    else -> "Hey — you almost clipped me with your driving earlier! I haven't forgotten that."
                }
                NpcMemoryEventType.VEHICLE_HORN_STARTLE ->
                    "Oh, the horn-blaster is back. You startled half the block earlier — make this quick."
                else -> when (tone) {
                    NpcInteractionTone.BLUNT -> "Look, we didn't exactly leave off on good terms. State your business and move on."
                    else -> "I remember how our last run-in went. I'm really not in the mood for more trouble."
                }
            }

            memory.tier == NpcRelationshipTier.WARY || memory.hasUnresolvedIncident -> when (negEvent) {
                NpcMemoryEventType.VEHICLE_IMPACT,
                NpcMemoryEventType.VEHICLE_NEAR_MISS ->
                    "Oh — it's you. After that close call with your driving in ${memory.lastDistrictName.ifBlank { distName }}, I'm keeping an eye out."
                NpcMemoryEventType.VEHICLE_HORN_STARTLE ->
                    "Hey... I remember that loud horn you laid on near me. Everything calm now?"
                NpcMemoryEventType.PLAYER_SPRINT_STARTLE ->
                    "Whoa — easy this time. You came sprinting right past me earlier."
                NpcMemoryEventType.IMPATIENT_CUTOFF,
                NpcMemoryEventType.BRUSQUE_FRICTION ->
                    "Back again? Hope we can keep things smoother than last time."
                else ->
                    "I recognize you from earlier. Keep it respectful and we're fine."
            }

            memory.tier == NpcRelationshipTier.TRUSTED_ALLY -> {
                val topicRecall = when {
                    memory.hasDiscussed(NpcMemoryTopics.DIRECTIONS) ->
                        "Did those directions work out for you?"
                    memory.hasDiscussed(NpcMemoryTopics.WORK) ->
                        "Always nice chatting with someone who actually respects ${id.occupation.lowercase()} work."
                    memory.hasDiscussed(NpcMemoryTopics.DISTRICT) ->
                        "You know $distName almost as well as a local by now."
                    else ->
                        "Always brightens my afternoon running into you out here."
                }
                when (tone) {
                    NpcInteractionTone.BLUNT ->
                        "Hey, good to see someone reliable around $distName. $topicRecall"
                    NpcInteractionTone.HURRIED ->
                        "Hey, my favorite traveler! I've always got a minute for you — $topicRecall"
                    else ->
                        "Hey, good friend! $firstName here — so glad to catch you back in $distName. $topicRecall"
                }
            }

            memory.tier == NpcRelationshipTier.FRIENDLY -> {
                val recall = when {
                    memory.hasDiscussed(NpcMemoryTopics.WORK) ->
                        "Good seeing you again — still keeping busy as a ${id.occupation} out here."
                    memory.hasDiscussed(NpcMemoryTopics.DIRECTIONS) ->
                        "Hey again! Find your way around $distName alright after last time?"
                    memory.hasDiscussed(NpcMemoryTopics.INTRO) ->
                        "Hey, welcome back! Nice running into a familiar face in $distName."
                    else ->
                        "Hey again! Good to see you back on this block."
                }
                if (tone == NpcInteractionTone.BLUNT) {
                    "Back again? Fair enough — you've been decent company. What's on your mind?"
                } else {
                    recall
                }
            }

            else -> {
                // ACQUAINTANCE recognition
                val lastDist = memory.lastDistrictName.ifBlank { distName }
                when (tone) {
                    NpcInteractionTone.BLUNT ->
                        "Recognize you from around $lastDist. What do you need this time?"
                    NpcInteractionTone.CAUTIOUS ->
                        "Oh, hi again — I think we crossed paths near $lastDist earlier."
                    else ->
                        "Hey, I remember you from earlier in $lastDist! Good seeing you again."
                }
            }
        }
    }

    /**
     * Personality-dependent response when the player sincerely apologizes for earlier friction or reckless behavior.
     */
    fun apologyResponseLine(
        id: NpcIdentityProfile,
        tone: NpcInteractionTone,
        updatedMemory: NpcMemorySnapshot
    ): String = when {
        updatedMemory.tier == NpcRelationshipTier.HOSTILE -> when (tone) {
            NpcInteractionTone.BLUNT -> "Words are cheap after what happened, but fine — at least you owned up to it. Watch yourself."
            else -> "I appreciate you saying it, really, though I'm still shaken up. Give me a little space and drive safer."
        }
        updatedMemory.tier == NpcRelationshipTier.WARY -> when (tone) {
            NpcInteractionTone.BLUNT -> "Alright, fair enough — takes spine to admit it. Let's keep it civil from here."
            NpcInteractionTone.CAUTIOUS -> "Okay... thank you for apologizing. That honestly helps a lot."
            else -> "Thanks for clearing the air. We'll call it water under the bridge if you take it easy out there."
        }
        else -> when (tone) {
            NpcInteractionTone.WARM -> "Hey, don't even worry about it — we all have rough moments in traffic. Good to start fresh!"
            NpcInteractionTone.BLUNT -> "Good. Respect someone who owns a mistake. We're square."
            else -> "Apology accepted! Glad we cleared that up — always nicer keeping good energy in ${id.homeDistrict.displayName}."
        }
    }

    fun relationshipClosingLine(
        id: NpcIdentityProfile,
        tone: NpcInteractionTone,
        memory: NpcMemorySnapshot
    ): String? = when (memory.tier) {
        NpcRelationshipTier.TRUSTED_ALLY -> when (tone) {
            NpcInteractionTone.BLUNT -> "Take care out there. You ever need straight directions in ${id.homeDistrict.displayName}, you know where to find me."
            else -> "Always great catching up, friend! Don't be a stranger around ${id.homeDistrict.displayName}."
        }
        NpcRelationshipTier.HOSTILE ->
            "Just watch where you're going next time. We're done here."
        NpcRelationshipTier.WARY ->
            "Alright... take it easy out on the streets."
        else -> null
    }
}
