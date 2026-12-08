(function () {
  var root = document.getElementById("walk");
  if (!root) return;

  var statuses = {
    SUBMITTED: {
      title: "Ждёт решения руководителя",
      enters: "Сюда заявка попадает сразу, когда её создаёт регистратор.",
      edges: [
        ["APPROVED", "Руководитель", "комментарий не нужен"],
        ["REJECTED", "Руководитель", "нужен комментарий"],
        ["CANCELLED", "Администратор", "нужен комментарий"]
      ]
    },
    APPROVED: {
      title: "Согласована, ждёт мастера",
      enters: "Сюда переводит только руководитель. После записи в базу сервис заявок зовёт письма.",
      edges: [
        ["IN_PROGRESS", "Мастер", "комментарий не нужен"],
        ["CANCELLED", "Администратор", "нужен комментарий"]
      ]
    },
    IN_PROGRESS: {
      title: "Мастер чинит",
      enters: "Сюда переводит мастер из «согласована».",
      edges: [
        ["DONE", "Мастер", "комментарий не нужен"]
      ]
    },
    REJECTED: {
      title: "Отклонена",
      enters: "Конечный статус. Бронь оборудования снимается.",
      edges: []
    },
    DONE: {
      title: "Готово",
      enters: "Конечный статус. Бронь оборудования снимается.",
      edges: []
    },
    CANCELLED: {
      title: "Отменена",
      enters: "Конечный статус. Бронь оборудования снимается. Согласовать это не заменяет.",
      edges: []
    }
  };

  var out = document.getElementById("walk-out");
  root.querySelectorAll("button.status").forEach(function (button) {
    button.addEventListener("click", function () {
      root.querySelectorAll("button.status").forEach(function (other) {
        other.classList.remove("is-on");
      });
      button.classList.add("is-on");
      var item = statuses[button.dataset.status];
      var lines = "<p><b>" + item.title + ".</b> " + item.enters + "</p>";
      if (item.edges.length === 0) {
        lines += "<p>Дальше переходов нет. Следующую заявку на этот аппарат уже можно подать.</p>";
      } else {
        lines += "<ul>" + item.edges.map(function (edge) {
          return "<li>в <code>" + edge[0] + "</code> — " + edge[1] + ", " + edge[2] + "</li>";
        }).join("") + "</ul>";
      }
      out.innerHTML = lines;
    });
  });
})();
