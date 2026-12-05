import XCTest

final class DiaryUITests: XCTestCase {
    private func tapVisible(_ button: XCUIElement, in page: XCUIElement,
                            file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(button.waitForExistence(timeout: 15), file: file, line: line)
        for _ in 0..<5 {
            let viewport = page.frame.insetBy(dx: 0, dy: 8)
            let frame = button.frame
            if !frame.isEmpty && viewport.contains(frame) && button.isHittable {
                button.tap()
                return
            }
            if !frame.isEmpty && frame.midY < viewport.midY {
                page.swipeDown()
            } else {
                page.swipeUp()
            }
        }
        XCTFail("Could not scroll \(button.label) into the visible web view", file: file, line: line)
    }

    func testLocalAccountDeletionRequiresConfirmationAndReopensDiary() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launch()
        let page = app.webViews.firstMatch
        XCTAssertTrue(page.buttons["통화"].waitForExistence(timeout: 30))
        page.buttons["마음 일기"].tap()
        // The diary gains a metrics row after the native bridge finishes loading.
        let metrics = page.staticTexts.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "걸음", "수면")).firstMatch
        XCTAssertTrue(metrics.waitForExistence(timeout: 45))
        let settings = page.buttons["계정과 기록 삭제"]
        tapVisible(settings, in: page)
        let confirm = page.buttons["확인하고 삭제"]
        XCTAssertTrue(confirm.waitForExistence(timeout: 15))
        tapVisible(page.buttons["돌아가기"], in: page)
        let removed = NSPredicate(format: "exists == false")
        expectation(for: removed, evaluatedWith: confirm)
        waitForExpectations(timeout: 15)
        tapVisible(settings, in: page)
        tapVisible(confirm, in: page)
        expectation(for: removed, evaluatedWith: confirm)
        waitForExpectations(timeout: 25)
        XCTAssertTrue(page.staticTexts["합성 데모"].waitForExistence(timeout: 20))
    }

    func testChatIsHomeAndNearbyCareWorksBeforeSharing() {
        let app = XCUIApplication()
        app.launch()
        let page = app.webViews.firstMatch
        XCTAssertTrue(page.textFields["코치에게 메시지"].waitForExistence(timeout: 40))
        page.buttons["주변 병원 찾기"].tap()
        XCTAssertTrue(page.buttons["주변 병원 지도"].waitForExistence(timeout: 15))
        XCTAssertTrue(page.buttons["통화"].exists)
    }

    func testDemoOpensDiaryAndShowsSevenDays() {
        let app = XCUIApplication()
        app.launch()
        let page = app.webViews.firstMatch
        XCTAssertTrue(page.staticTexts["합성 데모"].waitForExistence(timeout: 45))
        let week = page.buttons["주간 회고"]
        XCTAssertTrue(week.exists)
        week.tap()
        XCTAssertTrue(page.staticTexts.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "걸음", "수면")).firstMatch.waitForExistence(timeout: 20))
        let metrics = page.staticTexts.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "걸음", "수면"))
        XCTAssertEqual(metrics.count, 7)
    }
}
