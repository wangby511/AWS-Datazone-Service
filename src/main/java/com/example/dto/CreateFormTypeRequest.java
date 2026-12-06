package com.example.dto;

import com.example.model.FormType.FormTypeModel;
import lombok.Data;

@Data
public class CreateFormTypeRequest {
    private String name;
    private String description;
    private String owningProjectIdentifier;
    private FormTypeModel model;
    private String status;
}
