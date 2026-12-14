package mg.working.harahara.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Points d'entree des modules (redirections vers leur premiere page). */
@Controller
public class ModuleController {

    /** L'administration s'ouvre sur les parametres. */
    @GetMapping("/admin")
    public String admin() {
        return "redirect:/admin/parametres";
    }
}
