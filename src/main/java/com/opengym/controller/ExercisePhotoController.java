package com.opengym.controller;

import com.opengym.service.ExercisePhotoService;
import com.opengym.service.ExercisePhotoService.Match;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.PAYLOAD_TOO_LARGE;
import static org.springframework.http.MediaType.IMAGE_JPEG_VALUE;

/** 接收动作库的拍照识别请求。 */
@RestController
public class ExercisePhotoController {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private final ExercisePhotoService photos;

    public ExercisePhotoController(ExercisePhotoService photos) {
        this.photos = photos;
    }

    /** 读取大小受限的 JPEG 请求体，返回与动作库匹配的识别结果。 */
    @PostMapping(path = "/api/library/photo", consumes = IMAGE_JPEG_VALUE)
    Match recognize(HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > MAX_BYTES) {
            throw new ResponseStatusException(PAYLOAD_TOO_LARGE, "照片过大，请换一张照片。");
        }
        // 多读一个字节以识别超限请求，也能处理未声明长度的上传。
        byte[] image = request.getInputStream().readNBytes(MAX_BYTES + 1);
        if (image.length > MAX_BYTES) {
            throw new ResponseStatusException(PAYLOAD_TOO_LARGE, "照片过大，请换一张照片。");
        }
        return photos.recognize(image);
    }
}
