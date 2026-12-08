$version: "2"

namespace com.example.datazone

// ============================================================
// DataSource & DataSourceRun API
// ============================================================

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/data-sources", code: 200)
operation CreateDataSource {
    input: CreateDataSourceInput
    output: DataSourceOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/data-sources", code: 200)
operation ListDataSources {
    input: ListDataSourcesInput
    output: PaginatedListOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/data-sources/{identifier}", code: 200)
operation GetDataSource {
    input: DomainScopedIdInput
    output: DataSourceOutput
}

@http(method: "PATCH", uri: "/v2/domains/{domainIdentifier}/data-sources/{identifier}", code: 200)
operation UpdateDataSource {
    input: UpdateDataSourceInput
    output: DataSourceOutput
}

@idempotent
@http(method: "DELETE", uri: "/v2/domains/{domainIdentifier}/data-sources/{identifier}", code: 200)
operation DeleteDataSource {
    input: DomainScopedIdInput
    output: DataSourceOutput
}

@http(method: "POST", uri: "/v2/domains/{domainIdentifier}/data-sources/{identifier}/runs", code: 200)
operation StartDataSourceRun {
    input: StartDataSourceRunInput
    output: DataSourceRunOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/data-sources/{identifier}/runs", code: 200)
operation ListDataSourceRuns {
    input: ListDataSourceRunsInput
    output: PaginatedListOutput
}

@readonly
@http(method: "GET", uri: "/v2/domains/{domainIdentifier}/data-source-runs/{identifier}", code: 200)
operation GetDataSourceRun {
    input: DomainScopedIdInput
    output: DataSourceRunOutput
}

structure CreateDataSourceInput {
    @httpLabel
    @required
    domainIdentifier: String
    @required
    name: String
    description: String
    @required
    projectIdentifier: String
    environmentIdentifier: String
    @required
    type: String
    enableSetting: String
    publishOnImport: Boolean
    configuration: Document
    schedule: Document
    assetFormsInput: DocumentList
    recommendation: Document
    clientToken: String
}

structure ListDataSourcesInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpQuery("projectIdentifier")
    projectIdentifier: String
    @httpQuery("environmentIdentifier")
    environmentIdentifier: String
    @httpQuery("status")
    status: String
    @httpQuery("type")
    type: String
    @httpQuery("name")
    name: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure UpdateDataSourceInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    name: String
    description: String
    enableSetting: String
    publishOnImport: Boolean
    configuration: Document
    schedule: Document
    assetFormsInput: DocumentList
    recommendation: Document
    clientToken: String
}

structure DataSourceOutput {
    id: String
    domainId: String
    projectId: String
    environmentId: String
    name: String
    description: String
    type: String
    status: String
    enableSetting: String
    publishOnImport: Boolean
    configuration: Document
    schedule: Document
    assetFormsOutput: DocumentList
    lastRunAt: String
    lastRunStatus: String
    lastRunAssetCount: Integer
    createdAt: String
    updatedAt: String
}

structure StartDataSourceRunInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    clientToken: String
    discoveredAssets: DocumentList
}

structure ListDataSourceRunsInput {
    @httpLabel
    @required
    domainIdentifier: String
    @httpLabel
    @required
    identifier: String
    @httpQuery("status")
    status: String
    @httpQuery("maxResults")
    maxResults: Integer
    @httpQuery("nextToken")
    nextToken: String
}

structure DataSourceRunOutput {
    id: String
    domainId: String
    dataSourceId: String
    projectId: String
    type: String
    status: String
    runStatisticsForAssets: Document
    dataSourceConfigurationSnapshot: String
    errorMessage: Document
    startedAt: String
    stoppedAt: String
    createdAt: String
    updatedAt: String
}
