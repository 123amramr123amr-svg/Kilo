package com.personalaiagent.di

import com.personalaiagent.domain.usecase.schedule.ChatScheduledRun
import com.personalaiagent.domain.usecase.schedule.ScheduledRun
import com.personalaiagent.platform.AndroidRunNotifier
import com.personalaiagent.platform.RunNotifier
import com.personalaiagent.platform.ScheduleArmer
import com.personalaiagent.platform.ScheduleCoordinator
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** The two seams the scheduled-task feature is built on. */
@Module
@InstallIn(SingletonComponent::class)
abstract class ScheduleModule {

    @Binds
    @Singleton
    abstract fun bindScheduledRun(impl: ChatScheduledRun): ScheduledRun

    @Binds
    @Singleton
    abstract fun bindRunNotifier(impl: AndroidRunNotifier): RunNotifier

    @Binds
    @Singleton
    abstract fun bindScheduleArmer(impl: ScheduleCoordinator): ScheduleArmer
}
