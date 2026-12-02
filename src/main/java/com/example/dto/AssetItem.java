package com.example.dto;

import com.example.model.Asset;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Search API 返回的资产摘要结构（对齐 AWS DataZone AssetItem，主键字段名为 identifier）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AssetItem {
    private String identifier;
    private String domainId;
    private String owningProjectId;
    private String name;
    private String description;
    private String typeIdentifier;
    private String typeRevision;
    private String revision;
    private String externalIdentifier;
    private List<String> glossaryTerms;
    private String createdAt;
    private String createdBy;
    private String firstRevisionCreatedAt;
    private String firstRevisionCreatedBy;

    public static AssetItem fromAsset(Asset asset) {
        return AssetItem.builder()
                .identifier(asset.getId())
                .domainId(asset.getDomainId())
                .owningProjectId(asset.getOwningProjectId())
                .name(asset.getName())
                .description(asset.getDescription())
                .typeIdentifier(asset.getTypeIdentifier())
                .typeRevision(asset.getTypeRevision())
                .revision(asset.getRevision())
                .externalIdentifier(asset.getExternalIdentifier())
                .glossaryTerms(asset.getGlossaryTerms())
                .createdAt(asset.getCreatedAt())
                .createdBy(asset.getCreatedBy())
                .firstRevisionCreatedAt(asset.getFirstRevisionCreatedAt())
                .firstRevisionCreatedBy(asset.getFirstRevisionCreatedBy())
                .build();
    }
}
