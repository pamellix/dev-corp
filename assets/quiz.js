(function () {
  document.querySelectorAll("[data-quiz]").forEach(function (quiz) {
    var why = quiz.querySelector(".why");
    quiz.querySelectorAll("button.choice").forEach(function (button) {
      button.addEventListener("click", function () {
        if (quiz.dataset.done) return;
        quiz.dataset.done = "1";
        var ok = button.dataset.ok === "1";
        button.classList.add(ok ? "is-right" : "is-wrong");
        if (!ok) {
          var right = quiz.querySelector('button[data-ok="1"]');
          if (right) right.classList.add("is-right");
        }
        if (why) why.hidden = false;
        quiz.querySelectorAll("button.choice").forEach(function (other) {
          other.disabled = true;
        });
      });
    });
  });
})();
