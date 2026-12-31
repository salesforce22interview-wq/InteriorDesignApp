package com.vk.interiornotes.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanVisionTest {

    private val w = 1000
    private val h = 800

    /** Two rooms sharing an 8 px wall: A inner 100..420 × 100..400, B inner 428..800 × 100..400. */
    private fun plan(arc: Boolean = false, openRight: Boolean = false): PlanVision.Mask {
        val dark = BooleanArray(w * h)
        if (arc) {
            var a = 0.0
            while (a <= Math.PI / 2) {
                val x = (420 - 80 * kotlin.math.sin(a)).toInt()
                val y = (300 + 80 * kotlin.math.cos(a)).toInt()
                dark[y * w + x] = true
                a += 0.005
            }
        }
        fun fill(x0: Int, y0: Int, x1: Int, y1: Int, on: Boolean = true) {
            for (y in y0 until y1) for (x in x0 until x1) dark[y * w + x] = on
        }
        fill(92, 92, 808, 100)
        fill(92, 400, 808, 408)
        fill(92, 92, 100, 408)
        fill(420, 92, 428, 408)
        if (!openRight) fill(800, 92, 808, 408)
        fill(420, 300, 428, 380, on = false)          // door gap in room A's right wall
        fill(200, 400, 320, 408, on = false)          // window in room A's bottom wall
        for (y in 300..330) dark[y * w + 418] = true  // thin door frame / arc line
        for (x in 150..300) { dark[200 * w + x] = true; dark[260 * w + x] = true }  // bed outline
        for (y in 200..260) { dark[y * w + 150] = true; dark[y * w + 300] = true }
        return PlanVision.Mask(w, h, dark)
    }

    private fun n(x0: Float, y0: Float, x1: Float, y1: Float) = listOf(y0 / h * 1000, x0 / w * 1000, y1 / h * 1000, x1 / w * 1000)

    @Test fun boxSnapsToWallsNotTheDoorArc() {
        val b = PlanVision.snapRoom(plan(), floatArrayOf(110f, 105f, 350f, 395f))
        assertEquals(100f, b[0], 1.5f)
        assertEquals(100f, b[1], 1.5f)
        assertEquals(420f, b[2], 1.5f)
        assertEquals(400f, b[3], 1.5f)
    }

    @Test fun doorGoesOnTheWallWithTheGap() {
        val room = FloorPlan.Room(
            name = "Bedroom", printed = "10'8\" X 10'0\"", widthMm = 3048f, depthMm = 3251f,
            box = n(110f, 105f, 350f, 395f),
            openings = listOf(
                FloorPlan.PlanOpening(type = "door", side = "bottom", offsetMm = 100f, widthMm = 900f, box = n(418f, 300f, 430f, 380f)),
                FloorPlan.PlanOpening(type = "window", side = "top", box = n(195f, 398f, 325f, 410f)),
            ),
        )
        val r = FloorPlan.refine(FloorPlan.Result(listOf(room)), plan(), 1000f, 800f).rooms.single()
        assertEquals(3251f, r.widthMm, 1f)
        assertEquals(3048f, r.depthMm, 1f)
        val door = r.openings[0]
        assertEquals("right", door.side)
        assertEquals(200f * 3048f / 300f, door.offsetMm, 25f)
        assertEquals(80f * 3048f / 300f, door.widthMm, 25f)
        val window = r.openings[1]
        assertEquals("bottom", window.side)
        assertEquals(100f * 3251f / 320f, window.offsetMm, 25f)
        assertEquals(120f * 3251f / 320f, window.widthMm, 25f)
        assertEquals(Wall.RIGHT, FloorPlan.openings(r).first { it.kind == OpeningKind.DOOR }.wall)
    }

    @Test fun cornerDoorGoesOnTheWallTheArcSweeps() {
        fun pt(x: Float, y: Float) = listOf(y / h * 1000, x / w * 1000)
        val room = FloorPlan.Room(
            name = "Bedroom", printed = "10'8\" X 10'0\"", box = n(100f, 100f, 420f, 400f),
            openings = listOf(
                FloorPlan.PlanOpening(
                    type = "door", side = "right", box = n(340f, 320f, 420f, 400f),
                    hinge = pt(419f, 400f), latch = pt(340f, 401f),
                ),
                FloorPlan.PlanOpening(type = "door", side = "left", hinge = pt(430f, 450f), latch = pt(350f, 452f)),
            ),
        )
        val r = FloorPlan.refine(FloorPlan.Result(listOf(room)), null, 1000f, 800f).rooms.single()
        val d = r.openings[0]
        assertEquals("bottom", d.side)
        assertEquals(240f * 3251.2f / 320f, d.offsetMm, 30f)
        assertEquals(79f * 3251.2f / 320f, d.widthMm, 30f)
        val past = r.openings[1]
        assertEquals("bottom", past.side)
        assertEquals(3251.2f, past.offsetMm + past.widthMm, 5f)
    }

    @Test fun swingArcMakesItADoor() {
        val room = FloorPlan.Room(
            name = "Bedroom", printed = "10'8\" X 10'0\"", box = n(100f, 100f, 420f, 400f),
            openings = listOf(
                FloorPlan.PlanOpening(type = "window", side = "right", box = n(418f, 300f, 430f, 380f)),
                FloorPlan.PlanOpening(type = "window", side = "bottom", box = n(195f, 398f, 325f, 410f)),
            ),
        )
        val r = FloorPlan.refine(FloorPlan.Result(listOf(room)), plan(arc = true), 1000f, 800f).rooms.single()
        assertEquals("door", r.openings[0].type)
        assertEquals("window", r.openings[1].type)
    }

    @Test fun sideWithNoWallIsOpen() {
        val asked = FloorPlan.Room(name = "Living", printed = "12'2\" X 9'10\"", box = n(428f, 100f, 800f, 400f), openSides = listOf("right"))
        val silent = asked.copy(openSides = emptyList())
        val walled = asked.copy(openSides = listOf("left"))
        val m = plan(openRight = true)
        assertEquals(listOf("right"), FloorPlan.refine(FloorPlan.Result(listOf(asked)), m, 1000f, 800f).rooms.single().openSides)
        assertEquals(listOf("right"), FloorPlan.refine(FloorPlan.Result(listOf(silent)), m, 1000f, 800f).rooms.single().openSides)
        assertEquals(emptyList<String>(), FloorPlan.refine(FloorPlan.Result(listOf(walled)), plan(), 1000f, 800f).rooms.single().openSides)
        assertEquals(setOf(Wall.RIGHT), FloorPlan.openWalls(FloorPlan.refine(FloorPlan.Result(listOf(asked)), m, 1000f, 800f).rooms.single()))
    }

    @Test fun sidewaysPlanIsTurnedUpright() {
        val r = FloorPlan.Room(
            name = "Kitchen", widthMm = 2000f, depthMm = 3000f, box = listOf(100f, 200f, 400f, 300f), openSides = listOf("left"),
            openings = listOf(FloorPlan.PlanOpening(type = "door", side = "right", offsetMm = 500f, widthMm = 900f)),
        )
        val turned = FloorPlan.rotate(FloorPlan.Result(listOf(r), 90), 90)
        val t = turned.rooms.single()
        assertEquals(0, turned.rotation)
        assertEquals(listOf(200f, 600f, 300f, 900f), t.box)
        assertEquals(3000f, t.widthMm, 0.1f)
        assertEquals(2000f, t.depthMm, 0.1f)
        assertEquals(listOf("top"), t.openSides)
        val d = t.openings.single()
        assertEquals("bottom", d.side)
        assertEquals(3000f - 500f - 900f, d.offsetMm, 0.1f)
        assertEquals(r, FloorPlan.rotate(FloorPlan.Result(listOf(r)), 360).rooms.single())
        assertEquals(90, FloorPlan.parse("""{"rotation":"90","rooms":[{"name":"A"}]}""").rotation)
        assertEquals(270, FloorPlan.parse("""{"rotation":-90,"rooms":[]}""").rotation)
    }

    @Test fun zoomedReadPlacesOpeningsByFraction() {
        val read = FloorPlan.parseRoomRead(
            """{"box_2d":[200,100,800,900],"printed":"12'X10'","sides":{
              "top":{"wall":true,"openings":[{"type":"window","from":0.25,"to":0.75}]},
              "right":{"wall":"false","openings":[]},
              "bottom":{"wall":true,"openings":[{"type":"door","from":80,"to":100}]},
              "left":{"wall":true}}}""",
        )!!
        assertEquals(false, read.sides.getValue("right").wall)
        assertEquals(0.8f, read.sides.getValue("bottom").openings.single().from, 0.001f)

        val room = FloorPlan.Room(name = "M.Bed", box = n(100f, 100f, 420f, 400f), widthMm = 3000f, depthMm = 3000f)
        val crop = floatArrayOf(60f, 60f, 460f, 460f)
        val m = FloorPlan.mergeRoomRead(room, read, crop, 1000f, 800f, null)
        assertEquals(12 * 304.8f, m.widthMm, 1f)
        assertEquals(10 * 304.8f, m.depthMm, 1f)
        assertEquals(listOf("right"), m.openSides)
        val window = m.openings.first { it.type == "window" }
        assertEquals("top", window.side)
        assertEquals(0.25f * 12 * 304.8f, window.offsetMm, 1f)
        assertEquals(0.5f * 12 * 304.8f, window.widthMm, 1f)
        val door = m.openings.first { it.type == "door" }
        assertEquals("bottom", door.side)
        assertEquals(0.8f * 12 * 304.8f, door.offsetMm, 1f)
        assertEquals(140f / 800f * 1000f, m.box[0], 1f)
        assertEquals(100f, m.box[1], 1f)
    }

    @Test fun zoomedReadKeepsDoorsItMissed() {
        val read = FloorPlan.parseRoomRead("""{"box_2d":[100,100,900,900],"sides":{"bottom":{"wall":true,"openings":[{"type":"door","from":0.1,"to":0.35}]}}}""")!!
        val first = listOf(
            FloorPlan.PlanOpening(type = "door", side = "bottom", offsetMm = 350f, widthMm = 900f),
            FloorPlan.PlanOpening(type = "door", side = "right", offsetMm = 2000f, widthMm = 750f),
        )
        val room = FloorPlan.Room(name = "Bed", box = n(100f, 100f, 500f, 500f), widthMm = 3600f, depthMm = 3600f, openings = first)
        val m = FloorPlan.mergeRoomRead(room, read, floatArrayOf(100f, 100f, 500f, 500f), 1000f, 800f, null)
        assertEquals(2, m.openings.size)
        assertEquals(setOf("bottom", "right"), m.openings.map { it.side }.toSet())
    }

    @Test fun doorBetweenTwoRoomsGoesInBoth() {
        // Bedroom 3000 x 3000 on the left, toilet 1500 x 2000 to its right behind a 10 px (100 mm) wall.
        val bed = FloorPlan.Room(name = "Bed", box = n(100f, 100f, 400f, 400f), widthMm = 3000f, depthMm = 3000f,
            openings = listOf(FloorPlan.PlanOpening(type = "door", side = "right", offsetMm = 1800f, widthMm = 750f)))
        val toilet = FloorPlan.Room(name = "Toilet", box = n(410f, 200f, 560f, 400f), widthMm = 1500f, depthMm = 2000f,
            openings = listOf(FloorPlan.PlanOpening(type = "window", side = "left", offsetMm = 850f, widthMm = 600f)))
        val out = FloorPlan.shareDoors(listOf(bed, toilet), 1000f, 800f)
        assertEquals(bed, out[0])
        val d = out[1].openings.single()
        assertEquals("door", d.type)
        assertEquals("left", d.side)
        assertEquals(800f, d.offsetMm, 1f)
        assertEquals(750f, d.widthMm, 1f)
        assertEquals(out, FloorPlan.shareDoors(out, 1000f, 800f))
    }

    @Test fun archIsAnOpenPassageNotADoorOrWindow() {
        val living = FloorPlan.Room(name = "Living", box = n(100f, 100f, 400f, 400f), widthMm = 3000f, depthMm = 3000f,
            openings = listOf(FloorPlan.PlanOpening(type = "arch", side = "right", offsetMm = 600f, widthMm = 1800f)))
        val dining = FloorPlan.Room(name = "Dining", box = n(410f, 100f, 710f, 400f), widthMm = 3000f, depthMm = 3000f)
        val o = FloorPlan.openings(living).single()
        assertEquals(OpeningKind.ARCH, o.kind)
        assertEquals(0f, o.sill, 0.1f)
        val shared = FloorPlan.shareDoors(listOf(living, dining), 1000f, 800f)[1].openings.single()
        assertEquals("arch", shared.type)
        assertEquals("left", shared.side)
        assertEquals(OpeningKind.ARCH, parseOpening("Open arch"))
        assertEquals(OpeningKind.DOOR, parseOpening("Main door"))
        assertEquals(OpeningKind.WINDOW, parseOpening("Window"))
        assertEquals(OpeningKind.DOOR, FloorPlan.openings(living.copy(openings = listOf(living.openings[0].copy(type = "sliding door")))).single().kind)
    }

    @Test fun offlineParserFindsRoomSizeAndDoor() {
        val texts = listOf(
            PlanOcr.TextBox("MASTER BEDROOM", 180f, 210f, 320f, 235f),
            PlanOcr.TextBox("12'0\" X 10'0\"", 195f, 240f, 305f, 265f),
        )
        val rooms = OfflineFloorPlan.parse(plan(arc = true), w.toFloat(), h.toFloat(), texts)
        assertEquals(1, rooms.size)
        val r = rooms.single()
        assertEquals("Master Bedroom", r.name)
        assertEquals(12 * 304.8f, r.widthMm, 1f)
        assertEquals(10 * 304.8f, r.depthMm, 1f)
        assertTrue("box=${r.box} openings=${r.openings}", r.openings.any { it.type == "door" && it.side == "right" })
    }

    @Test fun offlineParserMergesSplitOcrSizeFragments() {
        val texts = listOf(
            PlanOcr.TextBox("BEDROOM", 200f, 205f, 300f, 230f),
            PlanOcr.TextBox("10'8\"", 185f, 238f, 230f, 260f),
            PlanOcr.TextBox("X", 236f, 239f, 250f, 260f),
            PlanOcr.TextBox("10'0\" (3.25 X 3.05)", 256f, 238f, 340f, 260f),
        )
        val rooms = OfflineFloorPlan.parse(plan(arc = true), w.toFloat(), h.toFloat(), texts)
        assertEquals(1, rooms.size)
        assertEquals(10 * 304.8f + 8 * 25.4f, rooms.single().widthMm, 2f)
        assertEquals(10 * 304.8f, rooms.single().depthMm, 2f)
    }

    @Test fun roughUserBoxSnapsToWallsAndFindsTheDoor() {
        val texts = listOf(
            PlanOcr.TextBox("BEDROOM", 200f, 205f, 300f, 230f),
            PlanOcr.TextBox("12'0\" X 10'0\"", 195f, 240f, 305f, 265f),
            PlanOcr.TextBox("KITCHEN", 600f, 205f, 700f, 230f),
        )
        val r = OfflineFloorPlan.roomFromBox(plan(arc = true), w.toFloat(), h.toFloat(), floatArrayOf(112f, 110f, 410f, 392f), texts, null, true, "Room 1")
        assertEquals("Bedroom", r.name)
        assertEquals(false, r.estimated)
        assertEquals(12 * 304.8f, r.widthMm, 1f)
        assertEquals(10 * 304.8f, r.depthMm, 1f)
        assertEquals(100f / h * 1000f, r.box[0], 2f)
        assertEquals(100f / w * 1000f, r.box[1], 2f)
        assertEquals(420f / w * 1000f, r.box[3], 2f)
        assertTrue("openings=${r.openings}", r.openings.any { it.type == "door" && it.side == "right" })

        val loose = OfflineFloorPlan.roomFromBox(null, w.toFloat(), h.toFloat(), floatArrayOf(500f, 120f, 700f, 320f), emptyList(), 10f, true, "Room 2")
        assertEquals("Room 2", loose.name)
        assertEquals(true, loose.estimated)
        assertEquals(2000f, loose.widthMm, 1f)
    }

    /** Decodes a test plan image from resources via desktop JDK ImageIO (not on the Android compile classpath). */
    private fun loadPlan(resource: String): PlanVision.Mask {
        val io = Class.forName("javax.imageio.ImageIO")
        val img = io.getMethod("read", java.net.URL::class.java).invoke(null, javaClass.classLoader!!.getResource(resource))!!
        val cls = img.javaClass
        val w = cls.getMethod("getWidth").invoke(img) as Int
        val h = cls.getMethod("getHeight").invoke(img) as Int
        val px = IntArray(w * h)
        val int = Int::class.javaPrimitiveType
        cls.getMethod("getRGB", int, int, int, int, IntArray::class.java, int, int).invoke(img, 0, 0, w, h, px, 0, w)
        return PlanVision.Mask.fromArgb(w, h, px)
    }

    private fun brochure(): PlanVision.Mask = loadPlan("brochure.jpg")

    @Test fun cadPrintoutDetectsDoubleLineWalls() {
        val m = loadPlan("cad.png")
        val r = OfflineFloorPlan.roomFromBox(m, m.w.toFloat(), m.h.toFloat(), floatArrayOf(280f, 5f, 415f, 118f), emptyList(), 30f, true, "M.Bed")
        val info = describe(r)
        assertTrue(info, r.openSides.isEmpty() || r.openSides.size <= 1)
        assertTrue(info, r.openings.isNotEmpty())
    }

    private fun describe(r: FloorPlan.Room) = "box=${r.box.map { it.toInt() }} open=${r.openSides} " +
        r.openings.joinToString { "${it.type}@${it.side} ${it.offsetMm.toInt()}+${it.widthMm.toInt()}" }

    @Test fun brochureSingleTapInsideMasterBedroomFindsWholeRoom() {
        val m = brochure()
        val fw = m.w.toFloat(); val fh = m.h.toFloat()
        val size = listOf(PlanOcr.TextBox("13'0\" X 11'0\"", 147f, 412f, 215f, 425f))
        val r = OfflineFloorPlan.roomFromTap(m, fw, fh, 190f, 450f, size, null, "Room 1")!!
        val info = describe(r)
        assertEquals(info, 108f, r.box[1] / 1000f * fw, 4f)
        assertEquals(info, 291f, r.box[3] / 1000f * fw, 4f)
        assertEquals(info, 378f, r.box[0] / 1000f * fh, 4f)
        assertEquals(info, 526f, r.box[2] / 1000f * fh, 4f)
        assertTrue(info, r.openings.any { it.side == "top" && it.type == "door" })
        assertTrue(info, r.openings.any { it.side == "right" && it.type == "door" })
        assertTrue(info, r.openings.any { it.side == "bottom" && it.type == "window" })
        assertTrue(info, r.openings.any { it.side == "left" && it.type == "window" })
    }

    @Test fun brochureMasterBedroomHasBothDoorsAndBothWindows() {
        val m = brochure()
        val fw = m.w.toFloat(); val fh = m.h.toFloat()
        val size = listOf(PlanOcr.TextBox("13'0\" X 11'0\"", 147f, 412f, 215f, 425f))
        // Rough box as dragged on the phone: past the outer wall to the dashed window outline.
        val r = OfflineFloorPlan.roomFromBox(m, fw, fh, floatArrayOf(86f, 362f, 300f, 540f), size, null, true, "Room 1")
        val info = describe(r)
        assertEquals(info, 108f, r.box[1] / 1000f * fw, 3f)
        assertEquals(info, 291f, r.box[3] / 1000f * fw, 3f)
        assertEquals(info, 378f, r.box[0] / 1000f * fh, 3f)
        assertEquals(info, 526f, r.box[2] / 1000f * fh, 3f)
        assertEquals(info, false, r.estimated)
        assertEquals(info, emptyList<String>(), r.openSides)
        fun has(type: String, side: String) = r.openings.any { it.side == side && it.type.contains(type) }
        assertTrue(info, has("door", "top"))
        assertTrue(info, has("door", "right"))
        assertTrue(info, has("window", "bottom"))
        assertTrue(info, has("window", "left"))
        assertTrue(info, r.openings.none { it.side == "top" && it.type == "window" })
    }

    @Test fun brochureLivingIsOpenToDiningAndSofaIsNotAWindow() {
        val m = brochure()
        val r = OfflineFloorPlan.roomFromBox(m, m.w.toFloat(), m.h.toFloat(), floatArrayOf(355f, 75f, 510f, 245f), emptyList(), 25f, true, "Living")
        val info = describe(r)
        assertEquals(info, listOf("bottom"), r.openSides)
        assertTrue(info, r.openings.any { it.side == "top" && it.type == "window" })
        assertTrue(info, r.openings.none { it.side == "left" && it.type == "window" })
    }

    @Test fun printedSizesSurviveTextRecognitionSlips() {
        fun mm(s: String) = FloorPlan.parsePrinted(s)
        assertEquals(13 * 304.8f, mm("13'O\" X 11'0\"")!!.first, 1f)
        assertEquals(11 * 304.8f, mm("13'0\" X l1'0\"")!!.second, 1f)
        assertEquals(13 * 304.8f, mm("130\" X 110\"")!!.first, 1f)
        assertEquals(10 * 304.8f + 8 * 25.4f, mm("10'8' X 10'0'")!!.first, 1f)
    }

    @Test fun batchedReadsAreMatchedByImageNumber() {
        val reads = FloorPlan.parseRoomReads(
            """{"rooms":[{"image":2,"box_2d":[1,2,3,4],"sides":{"top":{"wall":false}}},
                         {"image":1,"box_2d":[5,6,7,8],"sides":{"left":{"wall":true,"openings":[{"type":"door","from":0.1,"to":0.4}]}}}]}""",
            3,
        )
        assertEquals(listOf(5f, 6f, 7f, 8f), reads[0]!!.box)
        assertEquals("door", reads[0]!!.sides.getValue("left").openings.single().type)
        assertEquals(false, reads[1]!!.sides.getValue("top").wall)
        assertEquals(null, reads[2])
    }

    @Test fun printedSizeFollowsTheDrawnShape() {
        val room = FloorPlan.Room(name = "Bedroom", printed = "10'0\" X 13'0\"", box = n(100f, 100f, 420f, 400f))
        val r = FloorPlan.refine(FloorPlan.Result(listOf(room)), null, 1000f, 800f).rooms.single()
        assertEquals(13 * 304.8f, r.widthMm, 1f)
        assertEquals(10 * 304.8f, r.depthMm, 1f)
    }

    @Test fun unprintedRoomIsSizedFromThePlanScale() {
        val rooms = listOf(
            FloorPlan.Room(name = "Bedroom", printed = "10'8\" X 10'0\"", box = n(100f, 100f, 420f, 400f)),
            FloorPlan.Room(name = "Balcony", estimated = true, box = n(428f, 100f, 800f, 400f)),
        )
        val r = FloorPlan.refine(FloorPlan.Result(rooms), plan(), 1000f, 800f).rooms[1]
        assertEquals(372f * 3251.2f / 320f, r.widthMm, 40f)
    }

    @Test fun readsMessyAiAnswers() {
        val bare = FloorPlan.parse("""Here you go: [{"name":"Bedroom","widthMm":"3251 mm","depthMm":3048,"estimated":"false",
            "box_2d":{"ymin":100,"xmin":90,"ymax":300,"xmax":220},"openings":[{"type":"door","side":"Right","widthMm":"900mm","box_2d":[[1,2],[3,4]]}]}]""")
        val r = bare.rooms.single()
        assertEquals(3251f, r.widthMm, 0.1f)
        assertEquals(listOf(100f, 90f, 300f, 220f), r.box)
        assertEquals("right", r.openings.single().side)
        assertEquals(900f, r.openings.single().widthMm, 0.1f)
        assertEquals(listOf(1f, 2f, 3f, 4f), r.openings.single().box)

        val cut = FloorPlan.parse("""{"rooms":[{"name":"Kitchen","widthMm":2845,"depthMm":2845,"openings":[]},{"name":"Living","widthMm":32""")
        assertEquals(listOf("Kitchen"), cut.rooms.map { it.name })

        val nulls = FloorPlan.parse("""```json
{"rooms":[{"name":"Toilet","widthMm":null,"printed":null,"box_2d":null}]}
```""")
        assertEquals("Toilet", nulls.rooms.single().name)
    }

    @Test fun parsesCommonPrintedFormats() {
        fun p(s: String): Pair<Float, Float> = FloorPlan.parsePrinted(s).also { assertNotNull(s, it) }!!
        assertEquals(3251.2f, p("10'8\" X 10'0\"").first, 0.5f)
        assertEquals(3048f, p("10'-8\" x 10'").second, 0.5f)
        assertEquals(3962.4f, p("13’0”X11’0”").first, 0.5f)
        assertEquals(3250f, p("3.25 x 3.05").first, 0.5f)
        assertEquals(3050f, p("3250 X 3050").second, 0.5f)
        assertEquals(3048f, p("10 x 12").first, 0.5f)
    }
}
