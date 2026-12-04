import XCTest

final class DiaryUITests: XCTestCase {
    func testLocalAccountDeletionRequiresConfirmationAndReopensDiary() {
        let app = XCUIApplication()
        app.launch()
        let page = app.webViews.firstMatch
        let settings = page.buttons["계정과 기록 삭제"]
        XCTAssertTrue(settings.waitForExistence(timeout: 45))
        settings.tap()
        let confirm = page.buttons["확인하고 삭제"]
        XCTAssertTrue(confirm.waitForExistence(timeout: 10))
        page.buttons["돌아가기"].tap()
        XCTAssertFalse(confirm.exists)
        settings.tap()
        confirm.tap()
        let removed = NSPredicate(format: "exists == false")
        expectation(for: removed, evaluatedWith: confirm)
        waitForExpectations(timeout: 25)
        XCTAssertTrue(page.staticTexts["합성 데모"].waitForExistence(timeout: 20))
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
