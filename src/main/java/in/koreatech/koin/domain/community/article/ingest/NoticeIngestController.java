package in.koreatech.koin.domain.community.article.ingest;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;

import io.swagger.v3.oas.annotations.Hidden;
import lombok.RequiredArgsConstructor;

@Hidden
@RestController
@RequiredArgsConstructor
public class NoticeIngestController {

    private final NoticeIngestService service;

    @PostMapping("/internal/notice-batch/candidates")
    public NoticeIngestService.CandidatesResponse candidates(@RequestBody JsonNode request) {
        return service.candidates(request);
    }

    @PostMapping("/internal/notice-batch/snapshot")
    public NoticeIngestService.SnapshotResponse snapshot(@RequestBody JsonNode request) {
        return service.snapshot(request);
    }

    private final NoticeKeywordBatchService keywordBatchService;

    @PostMapping("/internal/notice-batch/keywords")
    public NoticeKeywordBatchService.AcceptedResponse keywords(@RequestBody JsonNode request) {
        return keywordBatchService.accept(request);
    }
}
