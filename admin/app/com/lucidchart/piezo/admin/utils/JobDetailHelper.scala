package com.lucidchart.piezo.admin.utils

import com.lucidchart.piezo.TriggerMonitoringModel
import com.lucidchart.piezo.admin.controllers.{JobDataHelper, JobFormHelper, TriggerHelper}
import org.quartz.*
import play.api.libs.json.*

object JobDetailHelper extends JobDataHelper {
  lazy val jobFormHelper = new JobFormHelper()

  implicit def jobDetailWrites(
    triggers: Seq[Trigger],
    triggerMonitoringModel: TriggerMonitoringModel,
  ): Writes[JobDetail] = Writes[JobDetail] { jobDetail =>
    val jobDataMap = jobDetail.getJobDataMap

    val jobKey = jobDetail.getKey
    Json.obj(
      "group" -> jobKey.getGroup,
      "name" -> jobKey.getName,
      "description" -> jobDetail.getDescription,
      "class" -> jobDetail.getJobClass.getName,
      "concurrent" -> jobDetail.isConcurrentExecutionDisallowed,
      "durable" -> jobDetail.isDurable,
      "requests-recovery" -> jobDetail.requestsRecovery,
      "job-data-map" -> Json.toJson(jobDataToMap(jobDataMap, jobKey.getName, jobKey.getGroup)),
      "triggers" -> Json.toJson(triggers)(using TriggerHelper.writesTriggerSeq(triggerMonitoringModel)),
    )
  }

  implicit def jobDetailSeqWrites(
    triggers: Seq[Trigger],
    triggerMonitoringModel: TriggerMonitoringModel,
  ): Writes[Seq[JobDetail]] =
    Writes.seq(using jobDetailWrites(triggers, triggerMonitoringModel))
}
