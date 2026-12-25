package com.nitditto.service;

import com.nitditto.payload.request.FareCopyRequest;
import com.nitditto.payload.response.FareCopyResponse;
import java.util.UUID;

public interface FareCopyService {

    FareCopyResponse copyFares(UUID userId, FareCopyRequest request);
}
