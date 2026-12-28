package com.smartdesk.service;

import com.smartdesk.model.Attachment;
import com.smartdesk.repo.AttachmentRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
@RequiredArgsConstructor
public class FileStorage {
    private final AttachmentRepository attachments;

    @Value("${smartdesk.upload-dir:./uploads}")
    private String uploadDir;

    public Attachment store(MultipartFile file, Long incidentId, Long uploadedBy) {
        try {
            Path dir = Paths.get(uploadDir).toAbsolutePath();
            Files.createDirectories(dir);
            String original = file.getOriginalFilename() == null ? "file" : file.getOriginalFilename().replaceAll("[^A-Za-z0-9._-]", "_");
            String stored = UUID.randomUUID() + "-" + original;
            file.transferTo(dir.resolve(stored));
            Attachment a = new Attachment();
            a.setIncidentId(incidentId);
            a.setFileName(original);
            a.setContentType(file.getContentType());
            a.setStoredName(stored);
            a.setSize(file.getSize());
            a.setUploadedBy(uploadedBy);
            return attachments.save(a);
        } catch (IOException e) {
            throw new IllegalStateException("Could not store file: " + e.getMessage());
        }
    }

    public Path resolve(String storedName) {
        return Paths.get(uploadDir).toAbsolutePath().resolve(storedName).normalize();
    }
}
