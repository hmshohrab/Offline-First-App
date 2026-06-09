import BackgroundTasks
import Foundation

/// App-level iOS BGTaskScheduler bridge.
///
/// Wire this from iosApp.swift/AppDelegate after you expose a Kotlin callback that runs
/// `createPlatformBackgroundSync(syncEngine).requestOneShot()`.
final class SyncBackgroundTaskRegistrar {
    static let taskIdentifier = "org.company.offline.cashbook.refresh"

    private let runSync: (@escaping () -> Void) -> Void

    init(runSync: @escaping (@escaping () -> Void) -> Void) {
        self.runSync = runSync
    }

    func register() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: Self.taskIdentifier, using: nil) { [weak self] task in
            self?.handle(task: task as! BGAppRefreshTask)
        }
    }

    func schedule() {
        let request = BGAppRefreshTaskRequest(identifier: Self.taskIdentifier)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 15 * 60)
        do {
            try BGTaskScheduler.shared.submit(request)
        } catch {
            print("Unable to schedule cashbook refresh: \(error)")
        }
    }

    private func handle(task: BGAppRefreshTask) {
        schedule()
        let queue = OperationQueue()
        task.expirationHandler = {
            queue.cancelAllOperations()
        }
        runSync {
            task.setTaskCompleted(success: true)
        }
    }
}
