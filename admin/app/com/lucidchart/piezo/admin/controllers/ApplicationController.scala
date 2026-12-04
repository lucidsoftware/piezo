package com.lucidchart.piezo.admin.controllers

import play.api.mvc.*

class ApplicationController(cc: ControllerComponents) extends AbstractController(cc) {

  def index: Action[AnyContent] = Action { request =>
    Ok(com.lucidchart.piezo.admin.views.html.index()(using request))
  }

}
