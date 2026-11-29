package com.example.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.example.handler.api.RouteHandler;
import com.example.handler.api.domain.*;
import com.example.handler.api.project.*;
import com.example.model.Domain;
import com.example.model.Project;
import com.example.utils.ResponseUtils;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbTable;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.util.HashMap;
import java.util.Map;

public class EnvironmentDispatcher implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final Map<String, Map<String, RouteHandler>> handlers = new HashMap<>();
    private final ObjectMapper objectMapper;

    public EnvironmentDispatcher() {
        DynamoDbClient ddb = DynamoDbClient.builder().build();
        DynamoDbEnhancedClient enhancedClient = DynamoDbEnhancedClient.builder().dynamoDbClient(ddb).build();
        this.objectMapper = createDefaultObjectMapper();

        String domainTableName = System.getenv("DOMAIN_TABLE_NAME");
        DynamoDbTable<Domain> domainTable = enhancedClient.table(domainTableName, TableSchema.fromBean(Domain.class));
        String projTableName = System.getenv("PROJ_TABLE_NAME");
        DynamoDbTable<Project> projTable = enhancedClient.table(projTableName, TableSchema.fromBean(Project.class));

        registerHandlers(domainTable, projTable, objectMapper);
    }

    public EnvironmentDispatcher(DynamoDbTable<Domain> domainTable, DynamoDbTable<Project> projTable, ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        registerHandlers(domainTable, projTable, objectMapper);
    }

    public static ObjectMapper createDefaultObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        return mapper;
    }

    private void register(String uri, String method, RouteHandler handler) {
        handlers.computeIfAbsent(uri, k -> new HashMap<>()).put(method, handler);
    }

    private void registerHandlers(DynamoDbTable<Domain> domainTable, DynamoDbTable<Project> projTable, ObjectMapper mapper) {
        // Domain API (/v2/domains)
        register("/v2/domains", "POST", new CreateDomain(domainTable, mapper));
        register("/v2/domains", "GET", new ListDomains(domainTable, mapper));
        register("/v2/domains/{domainIdentifier}", "GET", new GetDomain(domainTable, mapper));
        register("/v2/domains/{domainIdentifier}", "PUT", new UpdateDomain(domainTable, mapper));
        register("/v2/domains/{domainIdentifier}", "DELETE", new DeleteDomain(domainTable, projTable, mapper));

        // Project API (/v2/domains/{domainIdentifier}/projects)
        register("/v2/domains/{domainIdentifier}/projects", "POST", new CreateProject(projTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects", "GET", new ListProjects(projTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects/{identifier}", "GET", new GetProject(projTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects/{identifier}", "PATCH", new UpdateProject(projTable, domainTable, mapper));
        register("/v2/domains/{domainIdentifier}/projects/{identifier}", "DELETE", new DeleteProject(projTable, mapper));
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent request, Context context) {
        String resourcePath = request.getResource();
        String httpMethod = request.getHttpMethod();
        Map<String, RouteHandler> methodMap = handlers.get(resourcePath);

        if (methodMap != null) {
            RouteHandler handler = methodMap.get(httpMethod);
            if (handler != null) {
                return handler.handle(request);
            }
            return ResponseUtils.error(405, "MethodNotAllowedException", "Method Not Allowed: " + httpMethod, objectMapper);
        }
        return ResponseUtils.notFoundError("Resource Not Found: " + resourcePath, objectMapper);
    }
}
