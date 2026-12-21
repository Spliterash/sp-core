package ru.spliterash.core.graphql.scheduled

/** The permissions of the two mutations of scheduled operations; the runtime declares them, so they are not generated. */
object SchedulePermissions {
    val Schedule = ru.spliterash.core.annotations.GlobalPermission("scheduleOperation")
    val Cancel = ru.spliterash.core.annotations.GlobalPermission("cancelScheduledOperation")
}
