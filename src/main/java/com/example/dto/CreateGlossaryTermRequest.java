package com.example.dto;

import com.example.model.GlossaryTerm.TermRelations;
import lombok.Data;

import java.util.List;

@Data
public class CreateGlossaryTermRequest {
    private String glossaryIdentifier;
    private String name;
    private String shortDescription;
    private String longDescription;
    private String status;
    private TermRelations termRelations;
    private List<String> usageRestrictions;
    private String clientToken;
}
