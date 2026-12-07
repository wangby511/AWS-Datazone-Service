package com.example.dto;

import com.example.dto.CreateDataProductRequest.DataProductItemInput;
import lombok.Data;

import java.util.List;

@Data
public class CreateDataProductRevisionRequest {
    private String name;
    private String description;
    private List<DataProductItemInput> items;
    private List<FormInput> formsInput;
    private List<String> glossaryTerms;
    private String clientToken;
}
