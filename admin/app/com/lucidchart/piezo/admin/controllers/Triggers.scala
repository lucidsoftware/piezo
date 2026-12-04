package com.lucidchart.piezo.admin.controllers

import com.lucidchart.piezo.TriggerMonitoringPriority
import com.lucidchart.piezo.admin.models.{ModelComponents, MonitoringTeams}
import java.time.Instant
import org.quartz.*
import org.quartz.Trigger.TriggerState
import org.quartz.impl.triggers.{CronTriggerImpl, SimpleTriggerImpl}
import play.api.Logging
import play.api.libs.json.*
import play.api.mvc.*
import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.util.Try

class Triggers(
  scheduler: Scheduler,
  modelComponents: ModelComponents,
  cc: ControllerComponents,
  monitoringTeams: MonitoringTeams,
) extends AbstractController(cc)
    with Logging
    with ErrorLogging
    with play.api.i18n.I18nSupport {

  import modelComponents.*

  val triggerFormHelper = new TriggerFormHelper(scheduler, monitoringTeams)

  def firesFirst(time: Instant)(trigger1: Trigger, trigger2: Trigger): Boolean = {
    val d = java.util.Date.from(time)
    val time1 = trigger1.getFireTimeAfter(d)
    val time2 = trigger2.getFireTimeAfter(d)
    if (time2 == null) true
    else if (time1 == null) false
    else if (time1 != time2) time1.before(time2)
    else trigger1.getPriority > trigger2.getPriority
  }

  def getIndex: Action[AnyContent] = Action { implicit request =>
    val now = Instant.now()
    val allTriggers: List[Trigger] = TriggerHelper
      .getTriggersByGroup(scheduler)
      .flatMap { case (group, triggerKeys) =>
        triggerKeys.map(triggerKey => scheduler.getTrigger(triggerKey))
      }
      .toList
      .sortWith(firesFirst(now))
    Ok(
      com.lucidchart.piezo.admin.views.html.triggers(
        TriggerHelper.getTriggersByGroup(scheduler),
        None,
        allTriggers,
        scheduler.getMetaData,
      )(using request),
    )
  }

  def getTrigger(group: String, name: String): Action[AnyContent] = Action { implicit request =>
    val triggerKey = new TriggerKey(name, group)
    val triggerExists = scheduler.checkExists(triggerKey)
    if (!triggerExists) {
      val errorMsg = Some("Trigger " + group + " " + name + " not found")
      NotFound(com.lucidchart.piezo.admin.views.html.trigger(mutable.Buffer(), None, None, errorMsg)(using request))
    } else {
      try {
        val triggerDetail = scheduler.getTrigger(triggerKey)

        val history = {
          try {
            Some(triggerHistoryModel.getTrigger(triggerKey))
          } catch {
            case e: Exception => {
              logger.error("Failed to get trigger history")
              None
            }
          }
        }

        val (triggerMonitoringPriority, triggerMaxErrorTime, triggerMonitoringTeam) = Try {
          triggerMonitoringModel
            .getTriggerMonitoringRecord(
              triggerDetail.getKey,
            )
            .map { triggerMonitoringRecord =>
              (
                triggerMonitoringRecord.priority,
                triggerMonitoringRecord.maxSecondsInError,
                triggerMonitoringRecord.monitoringTeam,
              )
            }
            .getOrElse((TriggerMonitoringPriority.Low, 300, None))
        }.getOrElse {
          logger.error("Failed to get trigger monitoring info")
          (TriggerMonitoringPriority.Low, 300, None)
        }

        Ok(
          com.lucidchart.piezo.admin.views.html.trigger(
            TriggerHelper.getTriggersByGroup(scheduler),
            Some(triggerDetail),
            history,
            None,
            Some(triggerMonitoringPriority),
            triggerMaxErrorTime,
            triggerMonitoringTeam,
            triggerState = Some(scheduler.getTriggerState(triggerKey)),
          )(using request),
        )
      } catch {
        case e: Exception => {
          val errorMsg = "Exception caught getting trigger " + group + " " + name + ". -- " + e.getLocalizedMessage()
          logger.error(errorMsg, e)
          InternalServerError(
            com.lucidchart.piezo.admin.views.html.trigger(
              mutable.Buffer(),
              None,
              None,
              Some(errorMsg),
            )(using request),
          )
        }
      }
    }
  }

  def deleteTrigger(group: String, name: String): Action[AnyContent] = Action { request =>
    val triggerKey = new TriggerKey(name, group)
    val triggerExists = scheduler.checkExists(triggerKey)
    if (!triggerExists) {
      val errorMsg = Some("Trigger " + group + " " + name + " not found")
      NotFound(com.lucidchart.piezo.admin.views.html.trigger(mutable.Buffer(), None, None, errorMsg)(using request))
    } else {
      try {
        scheduler.unscheduleJob(triggerKey)
        triggerMonitoringModel.deleteTriggerMonitoringRecord(triggerKey)
        Ok(
          com.lucidchart.piezo.admin.views.html.trigger(
            TriggerHelper.getTriggersByGroup(scheduler),
            None,
            None,
          )(using request),
        )
      } catch {
        case e: Exception => {
          val errorMsg = "Exception caught deleting trigger " + group + " " + name + ". -- " + e.getLocalizedMessage()
          logger.error(errorMsg, e)
          InternalServerError(
            com.lucidchart.piezo.admin.views.html.trigger(
              mutable.Buffer(),
              None,
              None,
              Some(errorMsg),
            )(using request),
          )
        }
      }
    }
  }

  val formNewAction: Call = routes.Triggers.postTrigger()
  def formEditAction(group: String, name: String): Call = routes.Triggers.putTrigger(group, name)

  def getNewTriggerForm(
    triggerType: String = "cron",
    jobGroup: String = "",
    jobName: String = "",
    templateGroup: Option[String] = None,
    templateName: Option[String] = None,
  ): Action[AnyContent] = Action { implicit request =>
    templateGroup match {
      case Some(group) => getEditTrigger(group, templateName.get, true)
      case None =>
        val dummyTrigger = triggerType match {
          case "cron" => new DummyCronTrigger(jobGroup, jobName)
          case "simple" => new DummySimpleTrigger(jobGroup, jobName)
        }
        val newTriggerForm = triggerFormHelper.buildTriggerForm.fill(
          TriggerFormValue(dummyTrigger, TriggerMonitoringPriority.Low, 300, None),
        )
        Ok(
          com.lucidchart.piezo.admin.views.html.editTrigger(
            TriggerHelper.getTriggersByGroup(scheduler),
            scheduler.getJobGroupNames().asScala,
            monitoringTeams.value,
            newTriggerForm,
            formNewAction,
            false,
            false,
          ),
        )
    }
  }

  def getEditTrigger(group: String, name: String, isTemplate: Boolean)(implicit
    request: Request[AnyContent],
  ): Result = {
    val triggerKey = new TriggerKey(name, group)
    val triggerExists = scheduler.checkExists(triggerKey)
    if (!triggerExists) {
      val errorMsg = Some("Trigger " + group + " " + name + " not found")
      NotFound(com.lucidchart.piezo.admin.views.html.trigger(mutable.Buffer(), None, None, errorMsg)(using request))
    } else {
      val triggerDetail: Trigger = scheduler.getTrigger(triggerKey)
      val (triggerMonitoringPriority, triggerMaxErrorTime, triggerMonitoringTeam) = Try {
        triggerMonitoringModel
          .getTriggerMonitoringRecord(
            triggerDetail.getKey,
          )
          .map { triggerMonitoringRecord =>
            (
              triggerMonitoringRecord.priority,
              triggerMonitoringRecord.maxSecondsInError,
              triggerMonitoringRecord.monitoringTeam,
            )
          }
          .getOrElse((TriggerMonitoringPriority.Low, 300, None))
      }.getOrElse {
        logger.error("Failed to get trigger monitoring info")
        (TriggerMonitoringPriority.Low, 300, None)
      }
      val editTriggerForm = triggerFormHelper.buildTriggerForm.fill(
        TriggerFormValue(triggerDetail, triggerMonitoringPriority, triggerMaxErrorTime, triggerMonitoringTeam),
      )
      if (isTemplate) {
        Ok(
          com.lucidchart.piezo.admin.views.html.editTrigger(
            TriggerHelper.getTriggersByGroup(scheduler),
            scheduler.getJobGroupNames().asScala,
            monitoringTeams.value,
            editTriggerForm,
            formNewAction,
            false,
            isTemplate,
          ),
        )
      } else {
        Ok(
          com.lucidchart.piezo.admin.views.html.editTrigger(
            TriggerHelper.getTriggersByGroup(scheduler),
            scheduler.getJobGroupNames().asScala,
            monitoringTeams.value,
            editTriggerForm,
            formEditAction(group, name),
            true,
            isTemplate,
          ),
        )
      }
    }
  }

  def getEditTriggerAction(group: String, name: String): Action[AnyContent] = Action { implicit request =>
    getEditTrigger(group, name, false)
  }

  def putTrigger(group: String, name: String): Action[AnyContent] = Action { implicit request =>
    triggerFormHelper.buildTriggerForm
      .bindFromRequest()
      .fold(
        formWithErrors =>
          BadRequest(
            com.lucidchart.piezo.admin.views.html.editTrigger(
              TriggerHelper.getTriggersByGroup(scheduler),
              scheduler.getJobGroupNames().asScala,
              monitoringTeams.value,
              formWithErrors,
              formEditAction(group, name),
              true,
              false,
            ),
          ),
        value => {
          val TriggerFormValue(trigger, triggerMonitoringPriority, triggerMaxErrorTime, triggerMonitoringTeam) = value
          scheduler.rescheduleJob(trigger.getKey(), trigger)
          triggerMonitoringModel.setTriggerMonitoringRecord(
            trigger.getKey,
            triggerMonitoringPriority,
            triggerMaxErrorTime,
            triggerMonitoringTeam,
          )
          Redirect(routes.Triggers.getTrigger(trigger.getKey.getGroup(), trigger.getKey.getName()))
            .flashing("message" -> "Successfully added trigger.", "class" -> "")
        },
      )
  }

  def postTrigger(): Action[AnyContent] = Action { implicit request =>
    triggerFormHelper.buildTriggerForm
      .bindFromRequest()
      .fold(
        formWithErrors =>
          BadRequest(
            com.lucidchart.piezo.admin.views.html.editTrigger(
              TriggerHelper.getTriggersByGroup(scheduler),
              scheduler.getJobGroupNames().asScala,
              monitoringTeams.value,
              formWithErrors,
              formNewAction,
              false,
              false,
            ),
          ),
        value => {
          val TriggerFormValue(trigger, triggerMonitoringPriority, triggerMaxErrorTime, triggerMonitoringTeam) = value
          try {
            scheduler.scheduleJob(trigger)
            triggerMonitoringModel.setTriggerMonitoringRecord(
              trigger.getKey,
              triggerMonitoringPriority,
              triggerMaxErrorTime,
              triggerMonitoringTeam,
            )
            Redirect(routes.Triggers.getTrigger(trigger.getKey.getGroup(), trigger.getKey.getName()))
              .flashing("message" -> "Successfully added trigger.", "class" -> "")
          } catch {
            case alreadyExists: ObjectAlreadyExistsException =>
              val form = triggerFormHelper.buildTriggerForm.fill(
                TriggerFormValue(trigger, triggerMonitoringPriority, triggerMaxErrorTime, triggerMonitoringTeam),
              )
              Ok(
                com.lucidchart.piezo.admin.views.html.editTrigger(
                  TriggerHelper.getTriggersByGroup(scheduler),
                  scheduler.getJobGroupNames().asScala,
                  monitoringTeams.value,
                  form,
                  formNewAction,
                  false,
                  false,
                  errorMessage = Some("Please provide unique group-name pair"),
                ),
              )
          }
        },
      )
  }

  def triggerJob(group: String, name: String): Action[AnyContent] = Action { request =>
    val jobKey = new JobKey(name, group)

    if (scheduler.checkExists(jobKey)) {
      try {
        scheduler.triggerJob(jobKey)
        Ok
      } catch {
        case e: SchedulerException => {
          logger.error("Exception caught triggering job %s %s. -- %s".format(group, name, e.getLocalizedMessage), e)
          InternalServerError
        }
      }
    } else {
      NotFound
    }
  }

  def triggerJobOneTime(group: String, name: String, oneTimeJobId: Long): Action[AnyContent] = Action { request =>
    val jobKey = new JobKey(name, group)

    if (scheduler.checkExists(jobKey)) {
      try {
        // Only run a trigger, if we haven't seen this id before
        jobHistoryModel.addOneTimeJobIfNotExists(jobKey, oneTimeJobId).foreach { fireInstanceId =>
          // Single run trigger has its id passed to the scheduler via the job-data-map. The WorkerJobListener will
          // use that id to update the existing record in job_history table
          // Piezo-admin expects job-data-map values for triggers to be stored as strings
          val jobDataMap = jobHistoryModel.createJobDataMapForOneTimeJob(fireInstanceId)
          scheduler.triggerJob(jobKey, jobDataMap)
        }
        Ok
      } catch {
        case e: SchedulerException => {
          logger.error(
            "Exception caught triggering job one-time %s %s - %s. -- %s"
              .format(group, name, oneTimeJobId, e.getLocalizedMessage),
            e,
          )
          InternalServerError
        }
      }
    } else {
      NotFound
    }
  }

  def patchTrigger(group: String, name: String): Action[AnyContent] = Action { request =>
    val triggerKey = new TriggerKey(name, group)
    val triggerExists = scheduler.checkExists(triggerKey)
    if (!triggerExists) {
      NotFound(
        com.lucidchart.piezo.admin.views.html
          .trigger(mutable.Buffer(), None, None, errorMessage = Some(s"Trigger $group:$name not found"))(using request),
      )
    } else {
      request.body.asJson
        .map { json =>
          (json \ "state")
            .asOpt[String]
            .map { state =>
              if (state.equalsIgnoreCase(TriggerState.PAUSED.toString)) {
                scheduler.pauseTrigger(triggerKey)
              } else {
                val currentState = scheduler.getTriggerState(triggerKey).toString
                if (currentState == TriggerState.ERROR.toString) {
                  val trigger = scheduler.getTrigger(triggerKey)
                  scheduler.rescheduleJob(triggerKey, trigger)
                } else {
                  scheduler.resumeTrigger(triggerKey)
                }
              }
              Ok(Json.obj("state" -> scheduler.getTriggerState(triggerKey).toString))
            }
            .getOrElse {
              BadRequest("Missing parameter [state]")
            }
        }
        .getOrElse {
          BadRequest("Expecting Json data")
        }
    }
  }

  private trait DummyTrigger extends Trigger {
    override def getKey(): TriggerKey = { new TriggerKey("", "") }

    override def getJobKey(): JobKey = { new JobKey("", "") }

    override def getDescription() = ""
  }

  private class DummyCronTrigger(jobGroup: String, jobName: String) extends CronTriggerImpl with DummyTrigger {
    override def getCronExpression() = "7 7 7 * * ?"
    override def getJobKey(): JobKey = { new JobKey(jobName, jobGroup) }
  }

  private class DummySimpleTrigger(jobGroup: String, jobName: String) extends SimpleTriggerImpl with DummyTrigger {
    override def getJobKey(): JobKey = { new JobKey(jobName, jobGroup) }
  }
}
