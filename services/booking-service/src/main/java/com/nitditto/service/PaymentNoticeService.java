package com.nitditto.service;

import com.nitditto.payload.event.PaymentRefundSucceededEvent;
import com.nitditto.payload.event.PaymentTransactionFailedEvent;

/** Xếp email báo khách về tiền (thanh toán chưa thành công, đã hoàn xong) vào outbox; nhận lại cùng event không xếp trùng. */
public interface PaymentNoticeService {

  /** Chỉ khi booking còn PENDING: đã xác nhận hoặc hết hạn thì email này sai ngữ cảnh. */
  void notifyPaymentFailed(PaymentTransactionFailedEvent event);

  /** Chỉ khi booking đã huỷ và email huỷ chưa báo "đã hoàn"; hoàn tiền trùng của booking còn hiệu lực không gửi. */
  void notifyRefundSucceeded(PaymentRefundSucceededEvent event);
}
