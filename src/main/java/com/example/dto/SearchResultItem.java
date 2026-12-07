package com.example.dto;

import com.example.model.DataProduct;
import com.example.model.Glossary;
import com.example.model.GlossaryTerm;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchResultItem {
    private AssetItem assetItem;
    private DataProduct dataProductItem;
    private Glossary glossaryItem;
    private GlossaryTerm glossaryTermItem;
}
