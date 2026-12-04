addSbtPlugin("com.github.sbt" % "sbt-ci-release" % "1.12.1")

addSbtPlugin("org.playframework" % "sbt-plugin" % "3.0.12")

addSbtPlugin("org.scalameta" % "sbt-scalafmt" % "2.6.2")

libraryDependencies += "org.playframework" %% "play-json" % "3.0.6"

resolvers += Resolver.typesafeRepo("releases")
