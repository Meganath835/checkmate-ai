package com.checkmateai.coach;

import org.springframework.http.HttpStatus;

import com.checkmateai.common.error.ApiException;

public class CoachException extends ApiException {

    public CoachException(HttpStatus status, String code, String message) {
        super(status, code, message);
    }
}
