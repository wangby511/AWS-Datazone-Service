$version: "2"

namespace com.example.datazone

// ============================================================
// Notification API (/v2/domains/{domainIdentifier}/notifications)
// ============================================================

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/notifications", code: 200)
operation ListNotifications {
    input: ListNotificationsInput
    output: ListNotificationsOutput
}

structure ListNotificationsInput {
    @httpLabel
    @required
    domainIdentifier: String

    @httpQuery("type")
    type: String

    @httpQuery("taskStatus")
    taskStatus: String

    @httpQuery("subjects")
    subjects: String

    @httpQuery("afterTimestamp")
    afterTimestamp: String

    @httpQuery("beforeTimestamp")
    beforeTimestamp: String

    @httpQuery("maxResults")
    maxResults: Integer

    @httpQuery("nextToken")
    nextToken: String
}

structure ListNotificationsOutput {
    notifications: DocumentList
    nextToken: String
}
