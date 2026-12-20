package com.hawkins.gallery.controller;

import com.hawkins.gallery.service.AiSettingsService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@RequestMapping("/settings")
@Controller
public class AiSettingsController {
    private static final Logger log = LoggerFactory.getLogger(AiSettingsController.class);

    private final AiSettingsService aiSettingsService;
    private final Environment environment;

    public AiSettingsController(AiSettingsService aiSettingsService, Environment environment) {
        this.aiSettingsService = aiSettingsService;
        this.environment = environment;
    }

    @GetMapping
    public String settings(@RequestParam(defaultValue = "false") boolean saved, Model model) {
        model.addAttribute("settings", AiSettingsForm.from(environment, aiSettingsService.loadSettings()));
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
            aiSettingsService.saveSettings(settings.toProperties());
        } catch (DataAccessException ex) {
            log.error("Could not save AI settings to the database", ex);
            model.addAttribute("settings", settings);
            model.addAttribute("saveError", "Settings could not be saved to the database. Check database connection and permissions.");
            return "settings";
        }

        redirectAttributes.addAttribute("saved", true);
        return "redirect:/settings";
    }
}
