rootProject.name = "kachi"

include("gateway")
include("user-service")
include("collector-service")
include("collector-contract")
include("ai-service")
include("ai-contract")
include("story-service")
include("story-contract")
include("notification-contract")
include("notification-core")
include("notification-service")
include("notification-worker")
include("notification-routing")

include("web")

include("jooq-codegen")
include("e2e-test")
