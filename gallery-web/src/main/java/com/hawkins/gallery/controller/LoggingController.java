package com.hawkins.gallery.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import com.hawkins.gallery.service.LoggingService;

import lombok.RequiredArgsConstructor;

@Controller
@RequiredArgsConstructor
public class LoggingController {

    private final LoggingService loggingService;

    @GetMapping("/logging")
    public String logging() {
        return "logging";
    }

    @GetMapping("/logging/content")
    public String content(Model model) {
        model.addAttribute("logView", loggingService.logView());
        model.addAttribute("exceptions", loggingService.recentExceptions());
        return "fragments/logging-content";
    }
}
