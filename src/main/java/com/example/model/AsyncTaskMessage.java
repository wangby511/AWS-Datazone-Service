package com.example.model;

import com.example.dto.SimulatedAssetInput;
import com.example.model.StatusEnums.AsyncTaskType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Envelope published to SQS by API handlers and consumed by {@code AsyncControlPlaneWorker}
 * to advance long-running resource state machines asynchronously.
 */
@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class AsyncTaskMessage {

    private AsyncTaskType taskType;

    private String domainId;

    /**
     * Primary resource ID: environmentId, dataSourceRunId, or subscriptionGrantId.
     */
    private String resourceId;

    /**
     * Optional parent/linked resource ID: dataSourceId or subscriptionId.
     */
    private String secondaryResourceId;

    private String projectId;

    private String initiatedBy;

    private String enqueuedAt;

    /**
     * Optional simulated asset payload forwarded for EXECUTE_DATA_SOURCE_RUN jobs.
     */
    private List<SimulatedAssetInput> simulatedAssets;
}
