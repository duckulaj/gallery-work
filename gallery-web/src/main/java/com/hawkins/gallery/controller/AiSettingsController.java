package com.hawkins.gallery.controller;

import java.io.IOException;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.hawkins.gallery.service.AiSettingsFileService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RequestMapping("/settings")
@Slf4j
@Controller
@RequiredArgsConstructor
public class AiSettingsController {
    private final AiSettingsFileService settingsFile;
    private final Environment environment;

    @GetMapping
    public String settings(@RequestParam(defaultValue = "false") boolean saved, Model model) throws IOException {
        model.addAttribute("settings", AiSettingsForm.from(environment, settingsFile.load()));
        model.addAttribute("saved", saved);
        return "settings";
    }

    @PostMapping
    public String save(@Valid @ModelAttribute("settings") AiSettingsForm settings,
            BindingResult bindingResult, Model model, RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return "settings";
        }

        try {
            settingsFile.save(settings.toProperties());
        } catch (IOException ex) {
            log.error("Could not save AI settings", ex);
            model.addAttribute("saveError", "Settings could not be saved. Check the application data directory permissions.");
            return "settings";
        }

        redirectAttributes.addAttribute("saved", true);
        return "redirect:/settings";
    }
}
