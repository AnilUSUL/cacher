package com.example.cacher.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;
import com.fasterxml.jackson.annotation.JsonInclude;

public final class CacheWizardDtos {
    private CacheWizardDtos() {}
    public record Reference(@Positive long id, @NotNull @PositiveOrZero Long version) {}
    public record Selection<T>(@Valid Reference existing, @Valid T create,
                               @JsonInclude(JsonInclude.Include.NON_NULL) @Size(min=1,max=64) String draftKey) {
        public Selection(Reference existing,T create) { this(existing,create,null); }
        @com.fasterxml.jackson.annotation.JsonIgnore
        @AssertTrue(message="Mevcut tanım veya yeni tanım seçeneklerinden yalnızca birini seçin.")
        public boolean isExclusive() { return (existing==null?0:1)+(create==null?0:1)+(draftKey==null?0:1)==1; }
    }
    /** Existing + value = update; draftKey + value = create. Deletion is not supported. */
    public record Change<T>(@Size(min=1,max=64) String draftKey, @Valid Reference existing, @NotNull @Valid T value) {
        @com.fasterxml.jackson.annotation.JsonIgnore
        @AssertTrue public boolean isValidChange() {
            return existing!=null ? draftKey==null : draftKey!=null && !draftKey.isBlank() && value!=null;
        }
    }
    public record Changes(@Size(max=100) List<@NotNull @Valid Change<ClientSystemDtos.Input>> clients,
                          @Size(max=100) List<@NotNull @Valid Change<ExternalServiceDtos.Input>> externalServices,
                          @Size(max=100) List<@NotNull @Valid Change<Usage>> usages,
                          @Size(max=100) List<@NotNull @Valid Change<RequestPattern>> requestPatterns,
                          @Size(max=100) List<@NotNull @Valid Change<ResponsePattern>> responsePatterns,
                          @JsonInclude(JsonInclude.Include.NON_EMPTY) @Size(max=100) List<@NotNull @Valid Reference> requestPatternDeletions,
                          @JsonInclude(JsonInclude.Include.NON_EMPTY) @Size(max=100) List<@NotNull @Valid Reference> responsePatternDeletions) {
        public Changes(List<Change<ClientSystemDtos.Input>> clients,List<Change<ExternalServiceDtos.Input>> externalServices,
                List<Change<Usage>> usages,List<Change<RequestPattern>> requestPatterns,List<Change<ResponsePattern>> responsePatterns) {
            this(clients,externalServices,usages,requestPatterns,responsePatterns,null,null);
        }
        public Changes {
            clients=clients==null?List.of():List.copyOf(clients);
            externalServices=externalServices==null?List.of():List.copyOf(externalServices);
            usages=usages==null?List.of():List.copyOf(usages);
            requestPatterns=requestPatterns==null?List.of():List.copyOf(requestPatterns);
            responsePatterns=responsePatterns==null?List.of():List.copyOf(responsePatterns);
            requestPatternDeletions=requestPatternDeletions==null?List.of():List.copyOf(requestPatternDeletions);
            responsePatternDeletions=responsePatternDeletions==null?List.of():List.copyOf(responsePatternDeletions);
        }
    }
    public record Usage(@NotNull @Min(0) @Max(3153600000L) Long cacheSeconds,
                        @Min(0) Integer connectTimeout, @Min(0) Integer socketTimeout) {}
    public record RequestPattern(@NotBlank @Size(max=2048) String itemPath) {
        public RequestPattern { itemPath = itemPath == null ? null : itemPath.strip(); }
    }
    public record ResponsePattern(@NotBlank @Size(max=2048) String itemPath,
                                  @NotNull List<@NotNull String> itemPathValues) {
        public ResponsePattern { itemPath = itemPath == null ? null : itemPath.strip(); }
    }
    public record Input(@NotNull UUID operationId,
                        @NotNull @Valid Selection<ClientSystemDtos.Input> client,
                        @NotNull @Valid Selection<ExternalServiceDtos.Input> externalService,
                        @NotNull @Valid Selection<Usage> usage,
                        @NotNull @Valid Selection<RequestPattern> requestPattern,
                        @NotNull @Valid Selection<ResponsePattern> responsePattern,
                        @JsonInclude(JsonInclude.Include.NON_NULL) @Valid Changes changes) {
        public Input(UUID operationId,Selection<ClientSystemDtos.Input> client,Selection<ExternalServiceDtos.Input> externalService,
                Selection<Usage> usage,Selection<RequestPattern> requestPattern,Selection<ResponsePattern> responsePattern) {
            this(operationId,client,externalService,usage,requestPattern,responsePattern,null);
        }
    }
    public record Result(UUID operationId, long clientId, long externalServiceId, long serviceUsageId,
                         long requestPatternId, long responsePatternId) {}
}
