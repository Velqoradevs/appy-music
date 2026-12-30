import XCTest

/// Uses the app the way a listener would, and keeps a picture of every screen.
final class TourTests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = true
        app = XCUIApplication()
        app.launchEnvironment["APPY_SEED"] = ProcessInfo.processInfo.environment["APPY_SEED"] ?? "/tmp/appy-songs"
    }

    private func shot(_ name: String) {
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }
    private func seconds(_ text: String) -> Int { text.split(separator: ":").compactMap { Int($0) }.reduce(0) { $0 * 60 + $1 } }

    private func openPlayer() {
        let mini = app.buttons["mini"]
        XCTAssertTrue(mini.waitForExistence(timeout: 60))
        mini.tap()
        XCTAssertTrue(app.staticTexts["elapsed"].waitForExistence(timeout: 30))
    }
    private func wait(_ element: XCUIElement, _ rule: String, _ seconds: Double) {
        wait(for: [expectation(for: NSPredicate(format: rule), evaluatedWith: element)], timeout: seconds)
    }

    /// Two songs from this iPhone, and the mix between them.
    func testMix() throws {
        app.launchEnvironment["APPY_MEASURE"] = "1"
        app.launch()
        XCTAssertTrue(app.staticTexts["First Light 124"].firstMatch.waitForExistence(timeout: 90), "the songs were not added")
        shot("01-home")
        app.buttons["Settings"].firstMatch.tap()
        app.buttons["Playback and Automix"].firstMatch.tap()
        // Measuring keeps a small Mac busy, and a question asked meanwhile can run out of time by itself.
        sleep(45)
        let count = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Songs Measured' AND (label CONTAINS '2' OR value CONTAINS '2')")).firstMatch
        XCTAssertTrue(count.waitForExistence(timeout: 600), "the songs were not measured")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        sleep(1)
        app.buttons["Done"].tap()
        app.tabBars.buttons["Library"].tap()
        sleep(1)
        shot("02-library")
        // Home keeps its own copy of the song behind this page, so take the one a finger could reach.
        // It has to be there without scrolling: the songs are what this page is for.
        XCTAssertTrue(app.buttons["Sort Songs"].firstMatch.exists, "the songs cannot be sorted")
        let bar = app.tabBars.firstMatch.frame.minY
        let rows = app.buttons.containing(.staticText, identifier: "First Light 124").allElementsBoundByIndex
        try XCTUnwrap(rows.first { $0.isHittable && $0.frame.midY < bar }, "the song cannot be tapped").tap()
        openPlayer()
        let elapsed = app.staticTexts["elapsed"], title = app.staticTexts["title"]
        XCTAssertTrue(app.staticTexts["title"].label.contains("First Light"))
        wait(elapsed, "label != '0:00' AND label != '0:01'", 60)
        shot("03-now-playing")
        app.otherElements["scrubber"].firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.66, dy: 0.5)).tap()
        // Pictures only: asking the screen for its words can take longer than the mix does on a slow Mac.
        for i in 0..<16 { usleep(1_200_000); shot("05-mix-\(i)") }
        wait(title, "label CONTAINS 'Second Sun'", 120)
        shot("06-after-mix")
    }

    /// Empties the search field, and sees that it is empty: a slow simulator can miss a tap.
    private func clear(_ field: XCUIElement) {
        for _ in 0..<4 {
            field.tap()
            let cross = app.buttons["Clear text"].firstMatch
            if cross.waitForExistence(timeout: 10) { cross.tap() }
            sleep(2)
            let left = field.value as? String ?? ""
            if left.isEmpty || left == field.placeholderValue { return }
        }
        XCTFail("the search field could not be emptied")
    }

    /// YouTube Music, then a FLAC from a music server of the listener's own.
    func testWeb() throws {
        app.launchEnvironment["APPY_SERVER"] = "http://localhost:8123"
        app.launch()
        app.tabBars.buttons["Search"].tap()
        let field = app.searchFields.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 30))
        field.tap()
        field.typeText("jack johnson banana pancakes\n")
        XCTAssertTrue(app.staticTexts["Banana Pancakes"].firstMatch.waitForExistence(timeout: 60), "YouTube Music found nothing")
        sleep(8)
        shot("08-youtube-music")
        // An artist: who they are, and a page of their own.
        clear(field)
        field.typeText("jack johnson\n")
        let card = app.descendants(matching: .any)["artist-card"].firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 60), "the artist was not found")
        sleep(5)
        shot("08a-artist-card")
        card.tap()
        XCTAssertTrue(app.staticTexts["Top Songs"].firstMatch.waitForExistence(timeout: 60), "the artist's page did not open")
        sleep(6)
        shot("08b-artist")
        app.swipeUp()
        sleep(2)
        shot("08c-artist-albums")
        app.navigationBars.buttons.element(boundBy: 0).tap()
        sleep(2)
        XCTAssertFalse(app.segmentedControls.buttons["Lossless"].exists)
        clear(field)
        field.typeText("harbour lights\n")
        // YouTube has songs of that name too. This one is by the server's own band.
        let song = app.buttons.containing(.staticText, identifier: "Test Band").firstMatch
        XCTAssertTrue(song.waitForExistence(timeout: 60), "the music server found nothing")
        shot("09-lossless")
        song.tap()
        openPlayer()
        wait(app.staticTexts["elapsed"], "label != '0:00'", 120)
        sleep(6)
        shot("10-flac")
        app.buttons["Queue"].tap()
        sleep(2)
        shot("04-queue")
        app.otherElements["scrubber"].firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.5)).tap()
        sleep(4)
        shot("11-moved")
    }

    /// A shared playlist, read, matched and saved.
    func testLink() throws {
        app.launch()
        app.tabBars.buttons["Library"].tap()
        app.buttons["Import From a Link"].firstMatch.tap()
        let field = app.textFields["link"].firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 30))
        shot("30-link")
        field.tap()
        field.typeText("https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj\n")
        let bring = app.buttons["import"].firstMatch
        XCTAssertTrue(bring.waitForExistence(timeout: 60), "the list was not read")
        shot("31-link-read")
        bring.tap()
        let said = app.staticTexts["imported"].firstMatch
        wait(said, "label BEGINSWITH 'Saved'", 240)
        print("APPY import: \(said.label)")
        shot("32-link-saved")
        app.buttons["Open Playlist"].firstMatch.tap()
        sleep(3)
        shot("33-link-playlist")
    }

    /// As far as Google's own page: nobody's password belongs in a test.
    func testSignIn() throws {
        app.launch()
        app.buttons["Settings"].firstMatch.tap()
        app.buttons["Account"].firstMatch.tap()
        let button = app.buttons["Sign In with Google"].firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 60))
        shot("19-account")
        button.tap()
        XCTAssertTrue(app.webViews.textFields.firstMatch.waitForExistence(timeout: 300), "Google's page did not open")
        XCTAssertTrue(app.staticTexts["accounts.google.com"].firstMatch.exists)
        for i in 0..<4 { sleep(8); shot("20-google-\(i)") }
        // The page has to answer, not only exist: focus the field and see the keyboard come up.
        app.webViews.textFields.firstMatch.tap()
        sleep(5)
        shot("21-google-typing")
        print("APPY sign-in page: \(app.webViews.staticTexts.allElementsBoundByIndex.prefix(8).map(\.label))")
    }

    func testSettings() throws {
        app.launch()
        XCTAssertTrue(app.staticTexts["First Light 124"].firstMatch.waitForExistence(timeout: 90))
        app.buttons["Settings"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Done"].waitForExistence(timeout: 20))
        shot("13-settings")
        for name in ["Playback and Automix", "Sound and Equaliser", "DAC and Output", "Appearance", "Performance", "Lossless Sources", "Streaming and Storage", "Updates", "Your Listening", "Backup and Restore", "App Icon"] {
            let button = app.buttons[name].firstMatch
            // Under the title a row still counts as within reach, but the title takes the tap.
            let title = app.navigationBars["Settings"].firstMatch
            for _ in 0..<5 where !button.isHittable || button.frame.minY < title.frame.maxY + 8 {
                if name == "App Icon" || button.exists && button.frame.minY < title.frame.maxY + 8 { app.swipeDown() } else { app.swipeUp() }
            }
            XCTAssertTrue(button.waitForExistence(timeout: 15), "Missing setting: \(name)")
            button.tap()
            XCTAssertTrue(app.navigationBars[name].waitForExistence(timeout: 20), "\(name) did not open")
            shot("14-" + name.replacingOccurrences(of: " ", with: "-"))
            if name == "App Icon" {
                app.buttons["Gold"].firstMatch.tap()
                sleep(3)
                shot("16b-icon-changed")
                if app.alerts.firstMatch.exists { app.alerts.buttons.firstMatch.tap() }
            }
            app.navigationBars.buttons.element(boundBy: 0).tap()
            sleep(1)
        }
        app.buttons["Done"].firstMatch.tap()
    }

    /// Down by a drag, up again, and down by the handle: nothing may be left on the screen, and nothing may show at its sides.
    func testPlayerMoves() throws {
        app.launch()
        XCTAssertTrue(app.staticTexts["First Light 124"].firstMatch.waitForExistence(timeout: 90))
        app.staticTexts["First Light 124"].firstMatch.tap()
        openPlayer()
        sleep(1)
        let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25))
        from.press(forDuration: 0.05, thenDragTo: from.withOffset(CGVector(dx: 0, dy: 110)), withVelocity: XCUIGestureVelocity(160), thenHoldForDuration: 0.6)
        sleep(1)
        shot("40-let-go-early")
        XCTAssertTrue(app.staticTexts["elapsed"].exists, "a short drag closed the player")
        from.press(forDuration: 0.05, thenDragTo: from.withOffset(CGVector(dx: 0, dy: 420)), withVelocity: XCUIGestureVelocity(1200), thenHoldForDuration: 0)
        for i in 0..<3 { shot("41-closing-\(i)") }
        sleep(1)
        XCTAssertFalse(app.staticTexts["elapsed"].exists, "the player did not close")
        XCTAssertTrue(app.buttons["mini"].isHittable, "something was left over the page")
        openPlayer()
        app.buttons["close"].firstMatch.tap()
        sleep(1)
        XCTAssertTrue(app.buttons["mini"].isHittable)
        shot("42-closed")
        openPlayer()
        sleep(1)
        shot("43-full-cover")
        app.buttons["Lyrics"].firstMatch.tap()
        shot("44-cover-gliding")
        sleep(1)
        shot("45-lyrics")
        app.buttons["Lyrics"].firstMatch.tap()
        sleep(1)
        shot("46-cover-again")
        XCTAssertTrue(app.staticTexts["elapsed"].exists, "the player went away")
        // The menu under the app, and back again.
        app.buttons["close"].firstMatch.tap()
        sleep(1)
        app.buttons["Menu"].firstMatch.tap()
        XCTAssertTrue(app.buttons["drawer-Downloads"].waitForExistence(timeout: 20), "the menu did not open")
        sleep(1)
        shot("47-drawer")
        app.descendants(matching: .any)["drawer-close"].firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        sleep(1)
        shot("48-drawer-closed")
        XCTAssertFalse(app.buttons["drawer-Downloads"].exists, "the menu did not close")
        XCTAssertTrue(app.buttons["mini"].isHittable)
    }

    /// The pictures for the website and the project page.
    func testScreens() throws {
        app.launchEnvironment["APPY_SEED"] = "/tmp/appy-shots"
        app.launch()
        XCTAssertTrue(app.staticTexts["Blinding Lights"].firstMatch.waitForExistence(timeout: 90))
        sleep(6)
        shot("60-home")
        app.staticTexts["Blinding Lights"].firstMatch.tap()
        openPlayer()
        sleep(8)
        shot("61-player")
        app.buttons["More"].firstMatch.tap()
        sleep(1)
        shot("62-menu")
        app.buttons["Ambient Mode"].firstMatch.tap()
        sleep(4)
        shot("63-ambient")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        sleep(2)
        app.buttons["close"].firstMatch.tap()
        sleep(2)
        app.staticTexts["Amazing Grace"].firstMatch.tap()
        openPlayer()
        app.buttons["Lyrics"].firstMatch.tap()
        sleep(10)
        app.otherElements["scrubber"].firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.25, dy: 0.5)).tap()
        sleep(5)
        shot("64-lyrics")
        app.buttons["close"].firstMatch.tap()
        sleep(2)
        app.tabBars.buttons["Library"].tap()
        sleep(2)
        shot("65-library")
    }
}
