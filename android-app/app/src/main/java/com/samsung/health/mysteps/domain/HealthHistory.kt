package com.samsung.health.mysteps.domain

import com.samsung.android.sdk.health.data.HealthDataStore
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.health.mysteps.data.model.SleepData
import com.samsung.health.mysteps.data.model.StepData
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import javax.inject.Inject

data class HistoryAccess(val connectSteps: Boolean = false, val connectSleep: Boolean = false,
    val samsungSteps: Boolean = false, val samsungSleep: Boolean = false, val samsungGoal: Boolean = false,
    val otherConnectRecords: Boolean = false) {
    val steps get() = connectSteps || samsungSteps
    val sleep get() = connectSleep || samsungSleep
    val any get() = steps || sleep || otherConnectRecords || samsungGoal
    val summary get() = when {
        steps && sleep -> "걸음과 수면을 읽을 수 있어요."
        steps -> "걸음 읽기를 허용했어요."
        sleep -> "수면 읽기를 허용했어요."
        otherConnectRecords || samsungGoal -> "선택한 건강 항목을 읽을 수 있어요."
        else -> "보고 싶은 기록을 선택해 주세요."
    }
}

data class DayHistory(val access: HistoryAccess, val steps: StepData, val sleep: SleepData?,
    val stepsFailed: Boolean = false, val sleepFailed: Boolean = false)

/** The same Samsung record can reach both APIs. Select one result per metric. */
class HealthHistory @Inject constructor(private val connect: HealthConnectRecords, private val samsung: HealthDataStore,
    private val readSteps: ReadStepDataUseCase, private val readSleep: ReadSleepDataUseCase,
    private val readGoal: ReadStepGoalFromTodayUseCase) {

    suspend fun access(): HistoryAccess {
        val permissions = connect.grantedReadPermissions()
        val granted = try { samsung.getGrantedPermissions(Permissions.PERMISSIONS) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { emptySet<Permission>() }
        return HistoryAccess(HealthConnectRecords.STEPS in permissions, HealthConnectRecords.SLEEP in permissions,
            Permissions.STEPS in granted, Permissions.SLEEP in granted, Permissions.GOAL in granted,
            (permissions - HealthConnectRecords.dashboardPermissions).isNotEmpty())
    }

    suspend fun day(date: LocalDate): DayHistory = day(date, access())

    suspend fun day(date: LocalDate, granted: HistoryAccess): DayHistory {
        var stepsFailed = false
        var sleepFailed = false
        var steps: StepData? = null
        var sleep: SleepData? = null
        if (granted.connectSteps) try { steps = connect.daySteps(date)?.let { StepData(it, 0, arrayListOf()) } }
            catch (e: CancellationException) { throw e } catch (_: Exception) { stepsFailed = true }
        if (steps != null && granted.samsungGoal) {
            val goal = try { readGoal(date) } catch (e: CancellationException) { throw e } catch (_: Exception) { 0 }
            steps = steps.copy(goal = goal)
        }
        if (granted.samsungSteps && steps?.count == null) try { steps = readSteps(date, granted.samsungGoal) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { stepsFailed = true }
        if (granted.connectSleep) try { sleep = connect.nightSleep(date) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { sleepFailed = true }
        if (granted.samsungSleep && sleep == null) try { sleep = readSleep(date) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { sleepFailed = true }
        return DayHistory(granted, steps ?: StepData(null, 0, arrayListOf()), sleep,
            stepsFailed && steps?.count == null, sleepFailed && sleep == null)
    }
}
