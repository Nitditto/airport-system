package com.nitditto.exception;

import org.springframework.web.bind.MissingServletRequestParameterException;
import com.nitditto.payload.response.ApiResponse;
import feign.FeignException;
import feign.RetryableException;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

  @ExceptionHandler(ResourceNotFoundException.class)
  public ResponseEntity<ApiResponse<Void>> handleNotFound(final ResourceNotFoundException ex) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(ex.getMessage()));
  }

  @ExceptionHandler(ForbiddenException.class)
  public ResponseEntity<ApiResponse<Void>> handleForbidden(final ForbiddenException ex) {
    return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiResponse.error(ex.getMessage()));
  }

  @ExceptionHandler(BusinessException.class)
  public ResponseEntity<ApiResponse<Void>> handleBusiness(final BusinessException ex) {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiResponse.error(ex.getMessage()));
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ApiResponse<Void>> handleValidation(final MethodArgumentNotValidException ex) {
    final String message = ex.getBindingResult().getFieldErrors().stream()
        .map(error -> "%s: %s".formatted(error.getField(), error.getDefaultMessage()))
        .collect(Collectors.joining("; "));
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiResponse.error(message));
  }

  // Ràng buộc đặt thẳng trên tham số controller (vd. @Size(max = 200) List<UUID> ở batch-by-ids): Spring 7 ném
  // exception này thay cho MethodArgumentNotValidException. Không bắt thì rơi xuống catch-all thành 500.
  @ExceptionHandler(HandlerMethodValidationException.class)
  public ResponseEntity<ApiResponse<Void>> handleMethodValidation(final HandlerMethodValidationException ex) {
    final String message = ex.getAllErrors().stream().map(MessageSourceResolvable::getDefaultMessage)
        .collect(Collectors.joining("; "));
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiResponse.error(message));
  }

  // ?sort=<thuộc tính không tồn tại> trên endpoint nhận Pageable: lỗi của client, không phải 500.
  @ExceptionHandler(PropertyReferenceException.class)
  public ResponseEntity<ApiResponse<Void>> handleUnknownProperty(final PropertyReferenceException ex) {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(ApiResponse.error("Unknown sort property: " + ex.getPropertyName()));
  }

  @ExceptionHandler(MissingServletRequestParameterException.class)
  public ResponseEntity<ApiResponse<Void>> handleMissingParameter(final MissingServletRequestParameterException ex) {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(ApiResponse.error("Invalid or missing parameter: " + ex.getParameterName()));
  }

  // UUID sai định dạng ở @PathVariable, hoặc CabinClassType không khớp enum ở
  // GET /api/cabin-classes/aircraft/{id}/name/{cabinClass}. Lỗi của client -> 400, không phải 500.
  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(final MethodArgumentTypeMismatchException ex) {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
        .body(ApiResponse.error("Invalid value for parameter '%s': %s".formatted(ex.getName(), ex.getValue())));
  }

  // Nguồn chính: CabinClassType.valueOf(request.getName()) trong CabinClassMapper khi client
  // gửi name không khớp enum (vd. "economy" thay vì "ECONOMY").
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<ApiResponse<Void>> handleIllegalArgument(final IllegalArgumentException ex) {
    return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiResponse.error(ex.getMessage()));
  }

  // Vi phạm unique constraint: seat_maps.cabin_class_id, seats(seat_map_id, seat_number).
  // Không trả ex.getMessage() vì message của driver lộ tên bảng/cột ra ngoài.
  @ExceptionHandler(DataIntegrityViolationException.class)
  public ResponseEntity<ApiResponse<Void>> handleDataIntegrity(final DataIntegrityViolationException ex) {
    log.warn("Data integrity violation", ex);
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(ApiResponse.error("Operation conflicts with existing data"));
  }

  // Seat có @Version -> 2 request cùng sửa 1 ghế thì request đến sau ném lỗi này.
  // Đây là tranh chấp bình thường, client nên tải lại rồi thử lại, không phải lỗi server.
  @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
  public ResponseEntity<ApiResponse<Void>> handleOptimisticLock(final ObjectOptimisticLockingFailureException ex) {
    log.warn("Optimistic locking conflict", ex);
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(ApiResponse.error("This record was modified by another request, please reload and retry"));
  }

  // Lỗi từ service khác mà tầng service chưa dịch sang BusinessException/ResourceNotFoundException (feign-client.md).
  // Không trả ex.getMessage(): nó chứa URL nội bộ và body response của service đích. Chi tiết chỉ ghi log.
  @ExceptionHandler(FeignException.class)
  public ResponseEntity<ApiResponse<Void>> handleFeign(final FeignException ex) {
    final String target = ex.request() != null ? ex.request().httpMethod() + " " + ex.request().url() : "unknown";
    if (ex instanceof FeignException.NotFound) {
      // Id do client gửi trỏ tới bản ghi không tồn tại ở service đích.
      log.warn("Upstream resource not found: {}", target);
      return ResponseEntity.status(HttpStatus.NOT_FOUND)
          .body(ApiResponse.error("Referenced resource was not found"));
    }
    if (ex instanceof RetryableException || ex.status() < 0
        || ex.status() == HttpStatus.SERVICE_UNAVAILABLE.value()) {
      // Không kết nối được / timeout / chưa có instance trong Eureka — client có thể thử lại.
      log.error("Upstream service unavailable: {}", target, ex);
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ApiResponse.error("A dependent service is temporarily unavailable, please retry"));
    }
    log.error("Upstream call failed with status {}: {}", ex.status(), target, ex);
    return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
        .body(ApiResponse.error("A dependent service failed to process the request"));
  }

  // Lưới an toàn cuối cùng - không bao giờ để lộ stack trace/thông điệp nội bộ ra client.
  // Log đầy đủ ở server, trả về client một message chung chung.
  @ExceptionHandler(Exception.class)
  public ResponseEntity<ApiResponse<Void>> handleUnexpected(final Exception ex) {
    log.error("Unexpected error", ex);
    return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
        .body(ApiResponse.error("Internal server error"));
  }
}
