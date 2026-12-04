package com.lucidchart.piezo.admin.controllers

import play.api.Logging
import scala.annotation.nowarn

trait ErrorLogging { self: Logging =>
  @nowarn("id=235")
  def logExceptions[T](value: => T): T = {
    try {
      value
    } catch {
      case t: Throwable =>
        logger.error("Caught exception initializing class", t)
        throw t
    }
  }
}
