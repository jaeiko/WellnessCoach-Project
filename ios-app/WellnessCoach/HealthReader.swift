import Foundation
import HealthKit

struct DayRecord {
    var steps: Int?
    var sleep: Int?
}

final class HealthReader {
    private let store = HKHealthStore()
    private let steps = HKQuantityType.quantityType(forIdentifier: .stepCount)!
    private let sleep = HKCategoryType.categoryType(forIdentifier: .sleepAnalysis)!

    func authorize() async throws {
        guard HKHealthStore.isHealthDataAvailable() else { throw MindError("이 기기에서 건강 데이터를 사용할 수 없어요.") }
        try await store.requestAuthorization(toShare: [], read: [steps, sleep])
    }

    func read(_ date: Date) async -> DayRecord {
        let cal = Calendar.current
        let start = cal.startOfDay(for: date)
        guard let end = cal.date(byAdding: .day, value: 1, to: start),
              let noon = cal.date(bySettingHour: 12, minute: 0, second: 0, of: start),
              let prior = cal.date(byAdding: .day, value: -1, to: noon) else { return DayRecord() }
        async let count: Int? = withCheckedContinuation { continuation in
            let predicate = HKQuery.predicateForSamples(withStart: start, end: end, options: .strictStartDate)
            let query = HKStatisticsQuery(quantityType: steps, quantitySamplePredicate: predicate, options: .cumulativeSum) { _, stats, _ in
                continuation.resume(returning: (stats?.sumQuantity()).map { Int($0.doubleValue(for: .count())) })
            }
            store.execute(query)
        }
        async let minutes: Int? = withCheckedContinuation { continuation in
            let predicate = HKQuery.predicateForSamples(withStart: prior, end: noon, options: [])
            let query = HKSampleQuery(sampleType: sleep, predicate: predicate, limit: HKObjectQueryNoLimit,
                                      sortDescriptors: [NSSortDescriptor(key: HKSampleSortIdentifierStartDate, ascending: true)]) { _, samples, _ in
                let asleep = HKCategoryValueSleepAnalysis.allAsleepValues.map(\.rawValue)
                let intervals = (samples as? [HKCategorySample] ?? []).filter { asleep.contains($0.value) }
                var total = 0.0
                var last = prior
                for sample in intervals {
                    let begin = max(last, max(sample.startDate, prior))
                    let finish = min(noon, sample.endDate)
                    if finish > begin { total += finish.timeIntervalSince(begin); last = finish }
                }
                continuation.resume(returning: intervals.isEmpty ? nil : Int(total / 60))
            }
            store.execute(query)
        }
        return await DayRecord(steps: count, sleep: minutes)
    }
}
