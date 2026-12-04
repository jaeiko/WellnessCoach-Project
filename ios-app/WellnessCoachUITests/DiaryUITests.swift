import XCTest

final class DiaryUITests: XCTestCase {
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
